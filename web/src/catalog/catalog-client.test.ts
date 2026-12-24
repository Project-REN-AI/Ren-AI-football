// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from "vitest";
import { captureStdoutJsonLines } from "../observability/testing/capture-stdout";
import { type CatalogOperation, catalogExample, catalogExamples, catalogPath } from "../testing/catalog-contract";

import { CatalogServer } from "../testing/catalog-server";
import { problemBody } from "../testing/problem-contract";
import type { ApiResult } from "../http/api-request";
import { type CatalogClient, httpCatalogClient } from "./catalog-client";

const ID = "5b0b2f1e-4c3a-4d8e-9f10-2a3b4c5d6e7f";
const SEASON_ID = "7d4e5f60-7182-4a93-b4c5-d6e7f8091a2b";
const TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

let server: CatalogServer;
let client: CatalogClient;

beforeAll(async () => {
  server = await CatalogServer.start();
  client = httpCatalogClient(server.baseUrl, { timeoutMilliseconds: 200 });
});

afterEach(() => {
  server.reset();
  vi.restoreAllMocks();
});

afterAll(() => server.stop());

const CALLS: Record<CatalogOperation, (catalog: CatalogClient) => Promise<ApiResult<unknown>>> = {
  listCompetitions: (catalog) => catalog.listCompetitions({ offset: 0, limit: 50 }),
  getCompetition: (catalog) => catalog.getCompetition(ID),
  listCompetitionSeasons: (catalog) => catalog.listCompetitionSeasons(ID, { offset: 0, limit: 50 }),
  getSeason: (catalog) => catalog.getSeason(ID),
  listSeasonMatches: (catalog) => catalog.listSeasonMatches(ID, { offset: 0, limit: 50 }),
  listSeasonTeams: (catalog) => catalog.listSeasonTeams(ID, { offset: 0, limit: 50 }),
  getTeam: (catalog) => catalog.getTeam(ID),
  getMatch: (catalog) => catalog.getMatch(ID),
  listTeamSquad: (catalog) => catalog.listTeamSquad(ID, SEASON_ID, { offset: 0, limit: 50 }),
  getPlayer: (catalog) => catalog.getPlayer(ID),
  listPlayerSquads: (catalog) => catalog.listPlayerSquads(ID, { offset: 0, limit: 50 }),
};

function requestPath(operation: CatalogOperation): string {
  const path = catalogPath(operation).replace("{id}", ID);
  if (operation === "listTeamSquad") return `${path}?season=${SEASON_ID}&offset=0&limit=50`;
  return operation.startsWith("list") ? `${path}?offset=0&limit=50` : path;
}

const SUCCESSES = (Object.keys(CALLS) as CatalogOperation[]).flatMap((operation) =>
  catalogExamples(operation, 200).map(([name, body]): [CatalogOperation, string, unknown] => [operation, name, body]),
);

const NOT_FOUND = (
  [
    "getCompetition",
    "listCompetitionSeasons",
    "getSeason",
    "listSeasonMatches",
    "listSeasonTeams",
    "getTeam",
    "getMatch",
    "listPlayerSquads",
  ] as const
).flatMap((operation) =>
  catalogExamples(operation, 404).map(([, body]): [CatalogOperation, unknown] => [operation, body]),
);

const UNDOCUMENTED_NOT_FOUND: [CatalogOperation, unknown][] = [
  ["listTeamSquad", problemBody("catalog.team-not-found", { traceId: TRACE_ID })],
  ["listTeamSquad", problemBody("catalog.season-not-found", { traceId: TRACE_ID })],
  ["getPlayer", problemBody("catalog.player-not-found", { traceId: TRACE_ID })],
];

describe("httpCatalogClient", () => {
  it.each(SUCCESSES)("reads the %s example %s from the path of the operation", async (operation, _name, body) => {
    server.answer(requestPath(operation), { status: 200, body });

    expect(await CALLS[operation](client)).toEqual({ ok: true, value: body });
  });

  it("asks for the page it is given", async () => {
    const body = catalogExample("listCompetitions", "empty");
    server.answer("/competitions?offset=100&limit=50", { status: 200, body });

    expect(await client.listCompetitions({ offset: 100, limit: 50 })).toEqual({ ok: true, value: body });
  });

  it("asks for the Squad of the Season and the page it is given", async () => {
    const body = catalogExample("listTeamSquad", "squad");
    server.answer(`/teams/${ID}/squad?season=${SEASON_ID}&offset=50&limit=50`, { status: 200, body });

    expect(await client.listTeamSquad(ID, SEASON_ID, { offset: 50, limit: 50 })).toEqual({ ok: true, value: body });
  });

  it.each([...NOT_FOUND, ...UNDOCUMENTED_NOT_FOUND])(
    "answers the not-found Problem of %s with its code and trace id",
    async (operation, body) => {
      server.answer(requestPath(operation), { status: 404, body });

      expect(await CALLS[operation](client)).toEqual({
        ok: false,
        failure: { code: (body as { code: string }).code, traceId: TRACE_ID },
      });
    },
  );

  it("passes on the code of a server error Problem", async () => {
    const body = problemBody("common.internal-error", { status: 500, title: "Internal Error" });
    server.answer(requestPath("getSeason"), { status: 500, body });

    expect(await client.getSeason(ID)).toEqual({
      ok: false,
      failure: { code: "common.internal-error", traceId: "0af7651916cd43dd8448eb211c80319c" },
    });
  });

  it("calls the catalog unavailable when it answers an error that is not a Problem", async () => {
    server.answer(requestPath("getMatch"), { status: 502, body: "<html>Bad Gateway</html>", contentType: "text/html" });

    expect(await client.getMatch(ID)).toEqual({ ok: false, failure: { code: "common.dependency-unavailable" } });
  });

  it("calls the catalog unavailable when it does not answer in time", async () => {
    const [, body] = catalogExamples("getMatch", 200)[0] ?? [];
    server.answer(requestPath("getMatch"), { status: 200, body, hang: "before-headers" });

    expect(await client.getMatch(ID)).toEqual({ ok: false, failure: { code: "common.dependency-unavailable" } });
  });

  it.each([200, 404])(
    "calls the catalog unavailable when its %i body stops coming in time, and logs no contract break",
    async (status) => {
      const lines = captureStdoutJsonLines();
      const body =
        status === 200
          ? catalogExample("getCompetition", "premierLeague")
          : catalogExample("getCompetition", "notFound", 404);
      server.answer(requestPath("getCompetition"), { status, body, hang: "inside-body" });

      expect(await client.getCompetition(ID)).toEqual({
        ok: false,
        failure: { code: "common.dependency-unavailable" },
      });
      expect(lines()).toEqual([]);
    },
  );

  it("calls the catalog unavailable when nothing listens at its address", async () => {
    const closed = await CatalogServer.start();
    const unreachable = httpCatalogClient(closed.baseUrl);
    await closed.stop();

    expect(await unreachable.listCompetitions({ offset: 0, limit: 50 })).toEqual({
      ok: false,
      failure: { code: "common.dependency-unavailable" },
    });
  });

  it("fails with an internal error and logs it when a success body breaks the contract", async () => {
    const lines = captureStdoutJsonLines();
    server.answer(requestPath("getCompetition"), { status: 200, body: { id: ID, name: "Premier League" } });

    expect(await client.getCompetition(ID)).toEqual({ ok: false, failure: { code: "common.internal-error" } });
    expect(lines()).toEqual([
      expect.objectContaining({
        level: "ERROR",
        message: "catalog response breaks the contract",
        operation: "getCompetition",
      }),
    ]);
  });

  it("fails with an internal error when a success body is not JSON", async () => {
    captureStdoutJsonLines();
    server.answer(requestPath("getCompetition"), { status: 200, body: "{", contentType: "application/json" });

    expect(await client.getCompetition(ID)).toEqual({ ok: false, failure: { code: "common.internal-error" } });
  });

  it.each([
    ["getCompetition", "catalog.competition-not-found"],
    ["listCompetitionSeasons", "catalog.competition-not-found"],
    ["getSeason", "catalog.season-not-found"],
    ["listSeasonMatches", "catalog.season-not-found"],
    ["listSeasonTeams", "catalog.season-not-found"],
    ["getTeam", "catalog.team-not-found"],
    ["getMatch", "catalog.match-not-found"],
    ["listTeamSquad", "catalog.team-not-found"],
    ["getPlayer", "catalog.player-not-found"],
    ["listPlayerSquads", "catalog.player-not-found"],
  ] as const)(
    "answers %s with an id that is not a Ren Football id as not found, without asking",
    async (operation, code) => {
      const [, body] = catalogExamples("getMatch", 200)[0] ?? [];
      server.answer("/competitions", { status: 200, body });
      const call = {
        getCompetition: () => client.getCompetition("../competitions"),
        listCompetitionSeasons: () => client.listCompetitionSeasons("../competitions", { offset: 0, limit: 50 }),
        getSeason: () => client.getSeason("../competitions"),
        listSeasonMatches: () => client.listSeasonMatches("../competitions", { offset: 0, limit: 50 }),
        listSeasonTeams: () => client.listSeasonTeams("../competitions", { offset: 0, limit: 50 }),
        getTeam: () => client.getTeam("../competitions"),
        getMatch: () => client.getMatch("../competitions"),
        listTeamSquad: () => client.listTeamSquad("../competitions", SEASON_ID, { offset: 0, limit: 50 }),
        getPlayer: () => client.getPlayer("../competitions"),
        listPlayerSquads: () => client.listPlayerSquads("../competitions", { offset: 0, limit: 50 }),
      }[operation];

      expect(await call()).toEqual({ ok: false, failure: { code } });
    },
  );

  it.each([
    ["a Season id that is not a Ren Football id", ID, "../competitions", "catalog.season-not-found"],
    ["neither id a Ren Football id", "../competitions", "../competitions", "catalog.team-not-found"],
  ])("answers listTeamSquad with %s as not found, without asking", async (_name, team, season, code) => {
    server.answer("/competitions", { status: 200, body: catalogExample("listTeamSquad", "squad") });

    expect(await client.listTeamSquad(team, season, { offset: 0, limit: 50 })).toEqual({
      ok: false,
      failure: { code },
    });
  });
});
