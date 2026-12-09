// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import {
  type Competition,
  type Goals,
  type Match,
  MATCH_STATUSES,
  type MatchResult,
  type MatchStatus,
  type Page,
  type Season,
} from "../domain/catalog";

class ContractViolation extends Error {}

type Reader<T> = (value: unknown) => T;
type Fields = Record<string, unknown>;

const ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const DATE = /^\d{4}-\d{2}-\d{2}$/;
const INSTANT = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z$/;
const SEASON_LABEL = /^\d{4}(\/\d{2})?$/;
const MAX_LIMIT = 200;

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

function optional<T>(value: unknown, read: Reader<T>): { readonly present: true; readonly value: T } | null {
  return value === undefined ? null : { present: true, value: read(value) };
}

function competition(value: unknown): Competition {
  const fields = object(value, ["id", "name", "area"], ["id", "name", "area"]);
  return { id: text(fields["id"], ID), name: text(fields["name"]), area: text(fields["area"]) };
}

function season(value: unknown): Season {
  const members = ["id", "competition", "label", "startDate", "endDate", "updatedAt"];
  const fields = object(value, members, members.slice(0, -1));
  const updatedAt = optional(fields["updatedAt"], (instant) => text(instant, INSTANT));
  return {
    id: text(fields["id"], ID),
    competition: text(fields["competition"], ID),
    label: text(fields["label"], SEASON_LABEL),
    startDate: text(fields["startDate"], DATE),
    endDate: text(fields["endDate"], DATE),
    ...(updatedAt === null ? {} : { updatedAt: updatedAt.value }),
  };
}

function goals(value: unknown): Goals {
  const fields = object(value, ["home", "away"], ["home", "away"]);
  return { home: integer(fields["home"], 0), away: integer(fields["away"], 0) };
}

function matchResult(value: unknown): MatchResult {
  const fields = object(value, ["regularTime", "extraTime", "penalties"], ["regularTime"]);
  const extraTime = optional(fields["extraTime"], goals);
  const penalties = optional(fields["penalties"], goals);
  return {
    regularTime: goals(fields["regularTime"]),
    ...(extraTime === null ? {} : { extraTime: extraTime.value }),
    ...(penalties === null ? {} : { penalties: penalties.value }),
  };
}

function matchStatus(value: unknown): MatchStatus {
  const status = MATCH_STATUSES.find((candidate) => candidate === value);
  if (status === undefined) throw new ContractViolation("unknown MatchStatus");
  return status;
}

function match(value: unknown): Match {
  const fields = object(
    value,
    ["id", "season", "startsAt", "status", "result"],
    ["id", "season", "startsAt", "status"],
  );
  const status = matchStatus(fields["status"]);
  const result = optional(fields["result"], matchResult);
  if (result !== null && status !== "FINISHED") throw new ContractViolation("result on a Match not FINISHED");
  return {
    id: text(fields["id"], ID),
    season: text(fields["season"], ID),
    startsAt: text(fields["startsAt"], INSTANT),
    status,
    ...(result === null ? {} : { result: result.value }),
  };
}

function page<Item>(item: Reader<Item>): Reader<Page<Item>> {
  return (value) => {
    const members = ["items", "offset", "limit", "total"];
    const fields = object(value, members, members);
    const items = fields["items"];
    if (!Array.isArray(items)) throw new ContractViolation("items is not an array");
    return {
      items: items.map(item),
      offset: integer(fields["offset"], 0),
      limit: integer(fields["limit"], 1, MAX_LIMIT),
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
  getMatch: orNull(match),
} as const;
