// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import {
  CATALOG_OPERATIONS,
  type CatalogOperation,
  catalogExamples,
  catalogSchemaViolations,
} from "../testing/catalog-contract";
import { CATALOG_BODIES } from "./catalog-body";

const EXAMPLES: [CatalogOperation, string, unknown][] = CATALOG_OPERATIONS.flatMap((operation) =>
  catalogExamples(operation, 200).map(([name, body]): [CatalogOperation, string, unknown] => [operation, name, body]),
);

type Mutation = (body: Record<string, unknown>) => unknown;

const SEASON_ID = "7d4e5f60-7182-4a93-b4c5-d6e7f8091a2b";

function first(body: Record<string, unknown>): Record<string, unknown> {
  return (body["items"] as Record<string, unknown>[])[0] ?? {};
}

const INVALID: [CatalogOperation, string, Mutation][] = [
  ["listCompetitions", "not an object", () => []],
  ["listCompetitions", "items missing", ({ items: _items, ...rest }) => rest],
  ["listCompetitions", "an extra member", (body) => ({ ...body, next: "/competitions?offset=50" })],
  ["listCompetitions", "a negative offset", (body) => ({ ...body, offset: -1 })],
  ["listCompetitions", "a limit above 200", (body) => ({ ...body, limit: 201 })],
  ["listCompetitions", "a total that is not an integer", (body) => ({ ...body, total: 2.5 })],
  [
    "listCompetitions",
    "a Competition with an extra member",
    (body) => ({ ...body, items: [{ ...first(body), crest: "x.png" }] }),
  ],
  [
    "listCompetitions",
    "a Competition with an empty name",
    (body) => ({ ...body, items: [{ ...first(body), name: "" }] }),
  ],
  ["getCompetition", "an uppercase id", (body) => ({ ...body, id: String(body["id"]).toUpperCase() })],
  ["getCompetition", "a missing area", ({ area: _area, ...rest }) => rest],
  ["getSeason", "a label that is not a year", (body) => ({ ...body, label: "Temporada 2025" })],
  ["getSeason", "a start date with a time", (body) => ({ ...body, startDate: "2025-08-15T00:00:00Z" })],
  ["getSeason", "an update instant outside UTC", (body) => ({ ...body, updatedAt: "2026-12-09T00:12:45-03:00" })],
  ["getSeason", "a competition that is not an id", (body) => ({ ...body, competition: "PL" })],
  [
    "listCompetitionSeasons",
    "a Season without label",
    (body) => {
      const { label: _label, ...season } = first(body);
      return { ...body, items: [season] };
    },
  ],
  ["getMatch", "an unknown status", (body) => ({ ...body, status: "SUSPENDED" })],
  ["getMatch", "a result on a SCHEDULED Match", (body) => ({ ...body, status: "SCHEDULED" })],
  ["getMatch", "negative goals", (body) => ({ ...body, result: { regularTime: { home: -1, away: 0 } } })],
  ["getMatch", "a result without regular time", (body) => ({ ...body, result: { penalties: { home: 4, away: 3 } } })],
  [
    "getMatch",
    "goals with an extra member",
    (body) => ({ ...body, result: { regularTime: { home: 1, away: 0, ht: 1 } } }),
  ],
  ["getMatch", "a start instant without zone", (body) => ({ ...body, startsAt: "2025-08-15T19:00:00" })],
  ["getMatch", "a missing season", ({ season: _season, ...rest }) => rest],
  [
    "listSeasonMatches",
    "a Match with an extra member",
    (body) => ({ ...body, items: [{ ...first(body), venue: "Anfield" }] }),
  ],
  [
    "listSeasonMatches",
    "a Match of a season that is not an id",
    (body) => ({ ...body, items: [{ ...first(body), season: SEASON_ID.slice(1) }] }),
  ],
  ["listSeasonTeams", "a Team without name", (body) => ({ ...body, items: [{ id: first(body)["id"] }] })],
  [
    "listSeasonTeams",
    "a Team with a crest",
    (body) => ({ ...body, items: [{ ...first(body), crest: "https://example.org/crest.png" }] }),
  ],
  [
    "getTeam",
    "a current name that has ended",
    (body) => ({ ...body, name: { ...(body["name"] as object), until: "2026-02-01T03:00:00Z" } }),
  ],
  [
    "getTeam",
    "a former name that has not ended",
    (body) => ({ ...body, formerNames: [{ name: "Arsenal FC", since: "2025-07-01T03:00:00Z" }] }),
  ],
  [
    "getTeam",
    "a name in force since a date without time",
    (body) => ({ ...body, name: { name: "Arsenal", since: "2026-01-10" } }),
  ],
  ["getTeam", "missing Seasons", ({ seasons: _seasons, ...rest }) => rest],
  [
    "getTeam",
    "a Season with a label that is not a year",
    (body) => ({ ...body, seasons: [{ ...(body["seasons"] as object[])[0], label: "Temporada" }] }),
  ],
  ["getTeam", "a crest", (body) => ({ ...body, crest: "https://example.org/crest.png" })],
  ["listTeamSquad", "a Squad Membership without Player", (body) => ({ ...body, items: [{ shirtNumber: 7 }] })],
  ["listTeamSquad", "a negative shirt number", (body) => ({ ...body, items: [{ ...first(body), shirtNumber: -1 }] })],
  [
    "listTeamSquad",
    "a shirt number that is not an integer",
    (body) => ({ ...body, items: [{ ...first(body), shirtNumber: 7.5 }] }),
  ],
  ["listTeamSquad", "an empty position", (body) => ({ ...body, items: [{ ...first(body), position: "" }] })],
  [
    "listTeamSquad",
    "a Player with an extra member",
    (body) => ({ ...body, items: [{ ...first(body), player: { ...(first(body)["player"] as object), age: 25 } }] }),
  ],
  ["listTeamSquad", "a Squad Membership with a Team", (body) => ({ ...body, items: [{ ...first(body), team: "x" }] })],
  ["getPlayer", "a missing name", ({ name: _name, ...rest }) => rest],
  ["getPlayer", "a date of birth with a time", (body) => ({ ...body, dateOfBirth: "2001-09-05T00:00:00Z" })],
  ["getPlayer", "an empty nationality", (body) => ({ ...body, nationality: "" })],
  ["getPlayer", "an id that is not an id", (body) => ({ ...body, id: "saka" })],
  ["getPlayer", "an extra member", (body) => ({ ...body, height: 178 })],
  [
    "listPlayerSquads",
    "a Squad Membership without Team",
    (body) => {
      const { team: _team, ...membership } = first(body);
      return { ...body, items: [membership] };
    },
  ],
  [
    "listPlayerSquads",
    "a Season without Competition",
    (body) => ({ ...body, items: [{ ...first(body), season: { id: SEASON_ID, label: "2025/26" } }] }),
  ],
  [
    "listPlayerSquads",
    "a Team with an extra member",
    (body) => ({ ...body, items: [{ ...first(body), team: { ...(first(body)["team"] as object), crest: "x.png" } }] }),
  ],
  [
    "listPlayerSquads",
    "a negative shirt number",
    (body) => ({ ...body, items: [{ ...first(body), shirtNumber: -1 }] }),
  ],
  ["listPlayerSquads", "an empty position", (body) => ({ ...body, items: [{ ...first(body), position: "" }] })],
  [
    "listPlayerSquads",
    "a Player in place of the Team",
    (body) => ({ ...body, items: [{ ...first(body), player: "x" }] }),
  ],
];

function firstExample(operation: CatalogOperation): Record<string, unknown> {
  const [, body] = catalogExamples(operation, 200)[0] ?? [];
  return body as Record<string, unknown>;
}

describe("CATALOG_BODIES", () => {
  it("has examples for every operation it reads", () => {
    expect(CATALOG_OPERATIONS.filter((operation) => catalogExamples(operation, 200).length === 0)).toEqual([]);
  });

  it.each(EXAMPLES)("reads the %s example %s of the contract as it is", (operation, _name, body) => {
    expect(catalogSchemaViolations(operation, 200, body)).toEqual([]);
    expect(CATALOG_BODIES[operation](body)).toEqual(body);
  });

  it.each(INVALID)("rejects a %s body with %s, as the contract does", (operation, _name, mutation) => {
    const body = mutation(firstExample(operation));

    expect(catalogSchemaViolations(operation, 200, body)).not.toEqual([]);
    expect(CATALOG_BODIES[operation](body)).toBeNull();
  });
});
