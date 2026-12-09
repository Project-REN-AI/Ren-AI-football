// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Competition, Match, Page, Season } from "../domain/catalog";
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

export interface PageRequest {
  readonly offset: number;
  readonly limit: number;
}

/** The public read API of the catalog, as contracts/catalog/openapi.yaml describes it. */
export interface CatalogClient {
  listCompetitions(page: PageRequest): Promise<CatalogResult<Page<Competition>>>;
  getCompetition(id: string): Promise<CatalogResult<Competition>>;
  listCompetitionSeasons(id: string, page: PageRequest): Promise<CatalogResult<Page<Season>>>;
  getSeason(id: string): Promise<CatalogResult<Season>>;
  listSeasonMatches(id: string, page: PageRequest): Promise<CatalogResult<Page<Match>>>;
  getMatch(id: string): Promise<CatalogResult<Match>>;
}

type Operation = keyof typeof CATALOG_BODIES;

const DEFAULT_TIMEOUT_MILLISECONDS = 5000;
const UNAVAILABLE: CatalogResult<never> = {
  ok: false,
  failure: { code: "common.dependency-unavailable" as ProblemCode },
};
const BROKEN: CatalogResult<never> = { ok: false, failure: { code: "common.internal-error" as ProblemCode } };

async function json(response: Response): Promise<{ readonly body: unknown } | null> {
  try {
    return { body: await response.json() };
  } catch {
    return null;
  }
}

async function failure(response: Response): Promise<CatalogResult<never>> {
  const decoded = await json(response);
  const parsed = decoded === null ? null : parseProblem(decoded.body);
  if (parsed === null || !parsed.ok) return UNAVAILABLE;
  return { ok: false, failure: { code: parsed.problem.code, traceId: parsed.problem.traceId } };
}

/**
 * A CatalogClient over HTTP at `baseUrl`. A Problem answer fails with its ProblemCode; no answer within the timeout,
 * or an error answer that is not a Problem, fails with `common.dependency-unavailable`; a success body that breaks
 * the contract fails with `common.internal-error` and is logged.
 */
export function httpCatalogClient(
  baseUrl: string,
  { timeoutMilliseconds = DEFAULT_TIMEOUT_MILLISECONDS }: { readonly timeoutMilliseconds?: number } = {},
): CatalogClient {
  async function read<O extends Operation>(
    operation: O,
    path: string,
    page?: PageRequest,
  ): Promise<CatalogResult<NonNullable<ReturnType<(typeof CATALOG_BODIES)[O]>>>> {
    const query = page === undefined ? "" : `?offset=${page.offset}&limit=${page.limit}`;
    let response: Response;
    try {
      response = await fetch(`${baseUrl}${path}${query}`, { signal: AbortSignal.timeout(timeoutMilliseconds) });
    } catch {
      return UNAVAILABLE;
    }
    if (!response.ok) return failure(response);
    const decoded = await json(response);
    const value = decoded === null ? null : CATALOG_BODIES[operation](decoded.body);
    if (value === null) {
      logger.error("catalog response breaks the contract", { operation });
      return BROKEN;
    }
    return { ok: true, value: value as NonNullable<ReturnType<(typeof CATALOG_BODIES)[O]>> };
  }

  const segment = encodeURIComponent;
  return {
    listCompetitions: (page) => read("listCompetitions", "/competitions", page),
    getCompetition: (id) => read("getCompetition", `/competitions/${segment(id)}`),
    listCompetitionSeasons: (id, page) => read("listCompetitionSeasons", `/competitions/${segment(id)}/seasons`, page),
    getSeason: (id) => read("getSeason", `/seasons/${segment(id)}`),
    listSeasonMatches: (id, page) => read("listSeasonMatches", `/seasons/${segment(id)}/matches`, page),
    getMatch: (id) => read("getMatch", `/matches/${segment(id)}`),
  };
}
