// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type {
  Competition,
  Match,
  Page,
  Player,
  PlayerSquadMembership,
  Season,
  SquadMembership,
  Team,
  TeamSummary,
} from "../domain/catalog";
import type { PageRequest } from "../domain/pagination";
import { parseProblem, type ProblemCode } from "../domain/problem";
import { logger } from "../observability/logger";
import { CATALOG_BODIES } from "./catalog-body";

/** Why a read of the catalog failed: the ProblemCode to show and, when the catalog answered, its trace id. */
export interface CatalogFailure {
  readonly code: ProblemCode;
  readonly traceId?: string;
}

export type CatalogResult<T> =
  { readonly ok: true; readonly value: T } | { readonly ok: false; readonly failure: CatalogFailure };

/** The public read API of the catalog, as contracts/catalog/openapi.yaml describes it. */
export interface CatalogClient {
  listCompetitions(page: PageRequest): Promise<CatalogResult<Page<Competition>>>;
  getCompetition(id: string): Promise<CatalogResult<Competition>>;
  listCompetitionSeasons(id: string, page: PageRequest): Promise<CatalogResult<Page<Season>>>;
  getSeason(id: string): Promise<CatalogResult<Season>>;
  listSeasonMatches(id: string, page: PageRequest): Promise<CatalogResult<Page<Match>>>;
  listSeasonTeams(id: string, page: PageRequest): Promise<CatalogResult<Page<TeamSummary>>>;
  getTeam(id: string): Promise<CatalogResult<Team>>;
  getMatch(id: string): Promise<CatalogResult<Match>>;
  listTeamSquad(id: string, season: string, page: PageRequest): Promise<CatalogResult<Page<SquadMembership>>>;
  getPlayer(id: string): Promise<CatalogResult<Player>>;
  listPlayerSquads(id: string, page: PageRequest): Promise<CatalogResult<Page<PlayerSquadMembership>>>;
}

type Operation = keyof typeof CATALOG_BODIES;

const DEFAULT_TIMEOUT_MILLISECONDS = 5000;
const ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const UNAVAILABLE: CatalogResult<never> = {
  ok: false,
  failure: { code: "common.dependency-unavailable" as ProblemCode },
};
const BROKEN: CatalogResult<never> = { ok: false, failure: { code: "common.internal-error" as ProblemCode } };

interface Answer {
  readonly ok: boolean;
  readonly text: string;
}

async function answer(url: string, timeoutMilliseconds: number): Promise<Answer | null> {
  try {
    const response = await fetch(url, { signal: AbortSignal.timeout(timeoutMilliseconds) });
    return { ok: response.ok, text: await response.text() };
  } catch {
    return null;
  }
}

function json(text: string): { readonly body: unknown } | null {
  try {
    return { body: JSON.parse(text) as unknown };
  } catch {
    return null;
  }
}

function failure(text: string): CatalogResult<never> {
  const decoded = json(text);
  const parsed = decoded === null ? null : parseProblem(decoded.body);
  if (parsed === null || !parsed.ok) return UNAVAILABLE;
  return { ok: false, failure: { code: parsed.problem.code, traceId: parsed.problem.traceId } };
}

/**
 * A CatalogClient over HTTP at `baseUrl`. A Problem answer fails with its ProblemCode; no whole answer, headers and
 * body, within the timeout, or an error answer that is not a Problem, fails with `common.dependency-unavailable`; a success body that breaks
 * the contract fails with `common.internal-error` and is logged. An id that is not a Ren Football id fails, without a
 * request, with the not-found ProblemCode of its entity.
 */
export function httpCatalogClient(
  baseUrl: string,
  { timeoutMilliseconds = DEFAULT_TIMEOUT_MILLISECONDS }: { readonly timeoutMilliseconds?: number } = {},
): CatalogClient {
  async function read<O extends Operation>(
    operation: O,
    path: string,
    page?: PageRequest,
    filters: Readonly<Record<string, string>> = {},
  ): Promise<CatalogResult<NonNullable<ReturnType<(typeof CATALOG_BODIES)[O]>>>> {
    const parameters = new URLSearchParams(filters);
    if (page !== undefined) {
      parameters.set("offset", String(page.offset));
      parameters.set("limit", String(page.limit));
    }
    const query = parameters.size === 0 ? "" : `?${parameters.toString()}`;
    const received = await answer(`${baseUrl}${path}${query}`, timeoutMilliseconds);
    if (received === null) return UNAVAILABLE;
    if (!received.ok) return failure(received.text);
    const decoded = json(received.text);
    const value = decoded === null ? null : CATALOG_BODIES[operation](decoded.body);
    if (value === null) {
      logger.error("catalog response breaks the contract", { operation });
      return BROKEN;
    }
    return { ok: true, value: value as NonNullable<ReturnType<(typeof CATALOG_BODIES)[O]>> };
  }

  function readOne<O extends Operation>(
    operation: O,
    notFound: string,
    id: string,
    path: (id: string) => string,
    page?: PageRequest,
    filters?: Readonly<Record<string, string>>,
  ): Promise<CatalogResult<NonNullable<ReturnType<(typeof CATALOG_BODIES)[O]>>>> {
    if (!ID.test(id)) return Promise.resolve({ ok: false, failure: { code: notFound as ProblemCode } });
    return read(operation, path(id), page, filters);
  }

  const COMPETITION = "catalog.competition-not-found";
  const SEASON = "catalog.season-not-found";
  const TEAM = "catalog.team-not-found";
  const PLAYER = "catalog.player-not-found";
  return {
    listCompetitions: (page) => read("listCompetitions", "/competitions", page),
    getCompetition: (id) => readOne("getCompetition", COMPETITION, id, (valid) => `/competitions/${valid}`),
    listCompetitionSeasons: (id, page) =>
      readOne("listCompetitionSeasons", COMPETITION, id, (valid) => `/competitions/${valid}/seasons`, page),
    getSeason: (id) => readOne("getSeason", SEASON, id, (valid) => `/seasons/${valid}`),
    listSeasonMatches: (id, page) =>
      readOne("listSeasonMatches", SEASON, id, (valid) => `/seasons/${valid}/matches`, page),
    listSeasonTeams: (id, page) => readOne("listSeasonTeams", SEASON, id, (valid) => `/seasons/${valid}/teams`, page),
    getTeam: (id) => readOne("getTeam", TEAM, id, (valid) => `/teams/${valid}`),
    getMatch: (id) => readOne("getMatch", "catalog.match-not-found", id, (valid) => `/matches/${valid}`),
    listTeamSquad: (id, season, page) =>
      ID.test(id) && !ID.test(season)
        ? Promise.resolve({ ok: false, failure: { code: SEASON as ProblemCode } })
        : readOne("listTeamSquad", TEAM, id, (valid) => `/teams/${valid}/squad`, page, { season }),
    getPlayer: (id) => readOne("getPlayer", PLAYER, id, (valid) => `/players/${valid}`),
    listPlayerSquads: (id, page) =>
      readOne("listPlayerSquads", PLAYER, id, (valid) => `/players/${valid}/squads`, page),
  };
}
