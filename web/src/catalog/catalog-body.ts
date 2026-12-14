// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import {
  type Competition,
  type Goals,
  type Match,
  MATCH_STATUSES,
  MAX_PAGE_LIMIT,
  type MatchResult,
  type MatchStatus,
  type MatchTeam,
  type Page,
  type Player,
  type PlayerSquadMembership,
  type Season,
  type SquadMembership,
  type SquadPlayer,
  type Team,
  type TeamName,
  type TeamSeason,
  type TeamSummary,
} from "../domain/catalog";

class ContractViolation extends Error {}

type Reader<T> = (value: unknown) => T;
type Fields = Record<string, unknown>;

const ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const DATE = /^\d{4}-\d{2}-\d{2}$/;
const INSTANT = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z$/;
const SEASON_LABEL = /^\d{4}(\/\d{2})?$/;

function object(value: unknown, members: readonly string[], required: readonly string[]): Fields {
  if (typeof value !== "object" || value === null || Array.isArray(value)) throw new ContractViolation("not an object");
  const fields = value as Fields;
  if (Object.keys(fields).some((key) => !members.includes(key))) throw new ContractViolation("unexpected member");
  if (required.some((key) => fields[key] === undefined)) throw new ContractViolation("missing member");
  return fields;
}

function text(value: unknown, pattern?: RegExp): string {
  if (typeof value !== "string" || value.length === 0) throw new ContractViolation("not a non-empty string");
  if (pattern !== undefined && !pattern.test(value)) throw new ContractViolation("malformed string");
  return value;
}

function integer(value: unknown, minimum: number, maximum = Number.MAX_SAFE_INTEGER): number {
  if (typeof value !== "number" || !Number.isInteger(value) || value < minimum || value > maximum) {
    throw new ContractViolation("integer out of range");
  }
  return value;
}

function optional<Key extends string, T>(key: Key, value: unknown, read: Reader<T>): { readonly [K in Key]?: T } {
  return value === undefined ? {} : ({ [key]: read(value) } as { readonly [K in Key]?: T });
}

function competition(value: unknown): Competition {
  const fields = object(value, ["id", "name", "area"], ["id", "name", "area"]);
  return { id: text(fields["id"], ID), name: text(fields["name"]), area: text(fields["area"]) };
}

function season(value: unknown): Season {
  const required = ["id", "competition", "label", "startDate", "endDate"];
  const fields = object(value, [...required, "updatedAt"], required);
  return {
    id: text(fields["id"], ID),
    competition: text(fields["competition"], ID),
    label: text(fields["label"], SEASON_LABEL),
    startDate: text(fields["startDate"], DATE),
    endDate: text(fields["endDate"], DATE),
    ...optional("updatedAt", fields["updatedAt"], (instant) => text(instant, INSTANT)),
  };
}

function goals(value: unknown): Goals {
  const fields = object(value, ["home", "away"], ["home", "away"]);
  return { home: integer(fields["home"], 0), away: integer(fields["away"], 0) };
}

function matchResult(value: unknown): MatchResult {
  const fields = object(value, ["regularTime", "extraTime", "penalties"], ["regularTime"]);
  return {
    regularTime: goals(fields["regularTime"]),
    ...optional("extraTime", fields["extraTime"], goals),
    ...optional("penalties", fields["penalties"], goals),
  };
}

function matchStatus(value: unknown): MatchStatus {
  const status = MATCH_STATUSES.find((candidate) => candidate === value);
  if (status === undefined) throw new ContractViolation("unknown MatchStatus");
  return status;
}

function matchTeam(value: unknown): MatchTeam {
  const fields = object(value, ["id", "name"], ["id", "name"]);
  return { id: text(fields["id"], ID), name: text(fields["name"]) };
}

function match(value: unknown): Match {
  const required = ["id", "season", "homeTeam", "awayTeam", "startsAt", "status"];
  const fields = object(value, [...required, "result"], required);
  const status = matchStatus(fields["status"]);
  const result = optional("result", fields["result"], matchResult);
  if (result.result !== undefined && status !== "FINISHED") {
    throw new ContractViolation("result on a Match not FINISHED");
  }
  return {
    id: text(fields["id"], ID),
    season: text(fields["season"], ID),
    homeTeam: matchTeam(fields["homeTeam"]),
    awayTeam: matchTeam(fields["awayTeam"]),
    startsAt: text(fields["startsAt"], INSTANT),
    status,
    ...result,
  };
}

function teamSummary(value: unknown): TeamSummary {
  const fields = object(value, ["id", "name"], ["id", "name"]);
  return { id: text(fields["id"], ID), name: text(fields["name"]) };
}

function currentTeamName(value: unknown): TeamName {
  const fields = object(value, ["name", "since"], ["name", "since"]);
  return { name: text(fields["name"]), since: text(fields["since"], INSTANT) };
}

function formerTeamName(value: unknown): Required<TeamName> {
  const members = ["name", "since", "until"];
  const fields = object(value, members, members);
  return { name: text(fields["name"]), since: text(fields["since"], INSTANT), until: text(fields["until"], INSTANT) };
}

function teamSeason(value: unknown): TeamSeason {
  const fields = object(value, ["id", "competition", "label"], ["id", "competition", "label"]);
  return {
    id: text(fields["id"], ID),
    competition: text(fields["competition"], ID),
    label: text(fields["label"], SEASON_LABEL),
  };
}

function list<Item>(value: unknown, item: Reader<Item>): Item[] {
  if (!Array.isArray(value)) throw new ContractViolation("not an array");
  return value.map(item);
}

function team(value: unknown): Team {
  const members = ["id", "name", "formerNames", "seasons"];
  const fields = object(value, members, members);
  return {
    id: text(fields["id"], ID),
    name: currentTeamName(fields["name"]),
    formerNames: list(fields["formerNames"], formerTeamName),
    seasons: list(fields["seasons"], teamSeason),
  };
}

function player(value: unknown): Player {
  const fields = object(value, ["id", "name", "dateOfBirth", "nationality"], ["id", "name"]);
  return {
    id: text(fields["id"], ID),
    name: text(fields["name"]),
    ...optional("dateOfBirth", fields["dateOfBirth"], (date) => text(date, DATE)),
    ...optional("nationality", fields["nationality"], text),
  };
}

function squadPlayer(value: unknown): SquadPlayer {
  const fields = object(value, ["id", "name"], ["id", "name"]);
  return { id: text(fields["id"], ID), name: text(fields["name"]) };
}

function squadMembership(value: unknown): SquadMembership {
  const fields = object(value, ["player", "shirtNumber", "position"], ["player"]);
  return {
    player: squadPlayer(fields["player"]),
    ...optional("shirtNumber", fields["shirtNumber"], (number) => integer(number, 0)),
    ...optional("position", fields["position"], text),
  };
}

function playerSquadMembership(value: unknown): PlayerSquadMembership {
  const fields = object(value, ["team", "season", "shirtNumber", "position"], ["team", "season"]);
  return {
    team: teamSummary(fields["team"]),
    season: teamSeason(fields["season"]),
    ...optional("shirtNumber", fields["shirtNumber"], (number) => integer(number, 0)),
    ...optional("position", fields["position"], text),
  };
}

function page<Item>(item: Reader<Item>): Reader<Page<Item>> {
  return (value) => {
    const members = ["items", "offset", "limit", "total"];
    const fields = object(value, members, members);
    return {
      items: list(fields["items"], item),
      offset: integer(fields["offset"], 0),
      limit: integer(fields["limit"], 1, MAX_PAGE_LIMIT),
      total: integer(fields["total"], 0),
    };
  };
}

function orNull<T>(read: Reader<T>): (body: unknown) => T | null {
  return (body) => {
    try {
      return read(body);
    } catch (error) {
      if (error instanceof ContractViolation) return null;
      throw error;
    }
  };
}

/**
 * Readers of the JSON-decoded success body of each GET operation of contracts/catalog/openapi.yaml, by operationId:
 * the typed body when it keeps the contract, `null` when it breaks it.
 */
export const CATALOG_BODIES = {
  listCompetitions: orNull(page(competition)),
  getCompetition: orNull(competition),
  listCompetitionSeasons: orNull(page(season)),
  getSeason: orNull(season),
  listSeasonMatches: orNull(page(match)),
  listSeasonTeams: orNull(page(teamSummary)),
  getTeam: orNull(team),
  getMatch: orNull(match),
  listTeamSquad: orNull(page(squadMembership)),
  getPlayer: orNull(player),
  listPlayerSquads: orNull(page(playerSquadMembership)),
} as const;
