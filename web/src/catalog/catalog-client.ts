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
import type { ProblemCode } from "../domain/problem";
import { type ApiResult, apiRequest } from "../http/api-request";
import { ID } from "../http/contract-reader";
import { logger } from "../observability/logger";
import { CATALOG_BODIES } from "./catalog-body";

/** The public read API of the catalog, as contracts/catalog/openapi.yaml describes it. */
export interface CatalogClient {
  listCompetitions(page: PageRequest): Promise<ApiResult<Page<Competition>>>;
  getCompetition(id: string): Promise<ApiResult<Competition>>;
  listCompetitionSeasons(id: string, page: PageRequest): Promise<ApiResult<Page<Season>>>;
  getSeason(id: string): Promise<ApiResult<Season>>;
  listSeasonMatches(id: string, page: PageRequest): Promise<ApiResult<Page<Match>>>;
  listSeasonTeams(id: string, page: PageRequest): Promise<ApiResult<Page<TeamSummary>>>;
  getTeam(id: string): Promise<ApiResult<Team>>;
  getMatch(id: string): Promise<ApiResult<Match>>;
  listTeamSquad(id: string, season: string, page: PageRequest): Promise<ApiResult<Page<SquadMembership>>>;
  getPlayer(id: string): Promise<ApiResult<Player>>;
  listPlayerSquads(id: string, page: PageRequest): Promise<ApiResult<Page<PlayerSquadMembership>>>;
}

type Operation = keyof typeof CATALOG_BODIES;

const DEFAULT_TIMEOUT_MILLISECONDS = 5000;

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
  ): Promise<ApiResult<NonNullable<ReturnType<(typeof CATALOG_BODIES)[O]>>>> {
    const parameters = new URLSearchParams(filters);
    if (page !== undefined) {
      parameters.set("offset", String(page.offset));
      parameters.set("limit", String(page.limit));
    }
    const query = parameters.size === 0 ? "" : `?${parameters.toString()}`;
    return apiRequest(
      `${baseUrl}${path}${query}`,
      (body) => CATALOG_BODIES[operation](body) as ReturnType<(typeof CATALOG_BODIES)[O]>,
      {
        timeoutMilliseconds,
        onContractBreak: () => logger.error("catalog response breaks the contract", { operation }),
      },
    );
  }

  function readOne<O extends Operation>(
    operation: O,
    notFound: string,
    id: string,
    path: (id: string) => string,
    page?: PageRequest,
    filters?: Readonly<Record<string, string>>,
  ): Promise<ApiResult<NonNullable<ReturnType<(typeof CATALOG_BODIES)[O]>>>> {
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
