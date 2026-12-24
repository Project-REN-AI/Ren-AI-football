// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { isDeepStrictEqual } from "node:util";
import { describe, expect, it } from "vitest";
import {
  dereferenced,
  liveSchema,
  liveSchemaViolations,
  type LiveSchema,
  type LocatedSchema,
} from "../testing/live-contract";
import { LIVE_BODIES } from "./live-body";

type Json = Record<string, unknown>;
type Path = readonly (string | number)[];

const UUID = "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9";

function sampleText({ schema }: LocatedSchema): string {
  if (schema["format"] === "date-time") return "2026-12-23T18:30:00Z";
  return schema["pattern"] === undefined ? "Nina Prado" : UUID;
}

function sample(reference: LocatedSchema): unknown {
  const located = dereferenced(reference);
  const { document, schema } = located;
  const within = (child: unknown): LocatedSchema => ({ document, schema: child as LocatedSchema["schema"] });
  if (schema["const"] !== undefined) return schema["const"];
  if (Array.isArray(schema["enum"])) return schema["enum"][0];
  switch (schema["type"]) {
    case "object": {
      const members = Object.entries(schema["properties"] as Json);
      const full = Object.fromEntries(members.map(([key, child]) => [key, sample(within(child))]));
      return schema["title"] === "MatchEvent" ? fullEvent("PASS", full) : full;
    }
    case "array":
      return [sample(within(schema["items"]))];
    case "string":
      return sampleText(located);
    case "integer":
    case "number":
      return schema["minimum"] ?? 1;
    case "boolean":
      return false;
    default:
      throw new Error(`cannot sample ${JSON.stringify(schema)}`);
  }
}

function fullEvent(type: string, everyMember: Json): Json {
  let event: Json = { ...everyMember, type };
  for (const member of Object.keys(everyMember).filter((key) => key !== "type")) {
    const { [member]: _, ...without } = event;
    const violations = liveSchemaViolations("MatchEvent", event).length;
    if (liveSchemaViolations("MatchEvent", without).length < violations) event = without;
  }
  return event;
}

function enumValues(node: unknown): unknown[] {
  if (Array.isArray(node)) return node.flatMap(enumValues);
  if (typeof node !== "object" || node === null) return [];
  const own = [(node as Json)["enum"], (node as Json)["const"]].flat().filter((value) => value !== undefined);
  return [...own, ...Object.values(node).flatMap(enumValues)];
}

const EVENT_SCHEMA = liveSchema("MatchEvent");
const EVERY_MEMBER = Object.fromEntries(
  Object.entries(EVENT_SCHEMA.schema["properties"] as Json).map(([key, schema]) => [
    key,
    sample({ document: EVENT_SCHEMA.document, schema: schema as LocatedSchema["schema"] }),
  ]),
);
const TYPES = (EVENT_SCHEMA.schema["properties"] as { type: { enum: string[] } }).type.enum;

const REPLACEMENTS: readonly unknown[] = [
  ...new Set([
    ...enumValues(EVENT_SCHEMA.document),
    ...enumValues(liveSchema("Replay").document),
    null,
    "",
    "x",
    UUID.toUpperCase(),
    "2026-12-23",
    true,
    false,
    -1,
    0,
    0.5,
    1,
    2,
    5,
    6,
    59,
    60,
    200,
    201,
    86_399_999,
    86_400_000,
    2_147_483_647,
    2_147_483_648,
  ]),
  {},
  [],
];

function paths(node: unknown, path: Path = []): Path[] {
  if (typeof node !== "object" || node === null) return [path];
  return [path, ...Object.entries(node).flatMap(([key, child]) => paths(child, [...path, key]))];
}

function replaced(node: unknown, [head, ...rest]: Path, change: (value: unknown) => unknown): unknown {
  if (head === undefined) return change(node);
  if (Array.isArray(node)) {
    return node.map((child, index) => (String(index) === head ? replaced(child, rest, change) : child));
  }
  const fields = node as Json;
  return { ...fields, [head]: replaced(fields[head], rest, change) };
}

function isObject(value: unknown): value is Json {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function* mutations(value: unknown): Generator<unknown> {
  for (const path of paths(value)) {
    for (const replacement of REPLACEMENTS) yield replaced(value, path, () => replacement);
    yield replaced(value, path, (node) => (isObject(node) ? { ...node, unexpected: 1 } : node));
    yield replaced(value, path, (node) => (Array.isArray(node) ? Array(201).fill(node[0]) : node));
    const parent = path.slice(0, -1);
    const member = path.at(-1);
    if (member !== undefined) {
      yield replaced(value, parent, (node) =>
        isObject(node) ? Object.fromEntries(Object.entries(node).filter(([key]) => key !== member)) : [],
      );
    }
  }
}

function disagreements(name: keyof typeof LIVE_BODIES & LiveSchema, values: Iterable<unknown>): string[] {
  const found: string[] = [];
  for (const value of values) {
    const read = LIVE_BODIES[name](value);
    const violations = liveSchemaViolations(name, value);
    const accepted = read !== null;
    if (accepted !== (violations.length === 0)) {
      found.push(
        `${accepted ? "accepts" : "refuses"} ${JSON.stringify(value).slice(0, 2000)} (${violations.join("; ")})`,
      );
    } else if (accepted && !isDeepStrictEqual(read, value)) {
      found.push(`changes ${JSON.stringify(value).slice(0, 2000)}`);
    }
  }
  return found;
}

describe("LIVE_BODIES.MatchEvent", () => {
  it.each(TYPES)("reads a %s with everything the contract lets it carry", (type) => {
    const event = fullEvent(type, EVERY_MEMBER);

    expect(liveSchemaViolations("MatchEvent", event)).toEqual([]);
    expect(LIVE_BODIES.MatchEvent(event)).toEqual(event);
  });

  it.each(TYPES)("agrees with the contract on every change to a %s", (type) => {
    const event = fullEvent(type, EVERY_MEMBER);
    const withAnotherMember = Object.entries(EVERY_MEMBER).map(([key, value]) => ({ [key]: value, ...event }));

    expect(disagreements("MatchEvent", [...withAnotherMember, ...mutations(event)])).toEqual([]);
  });
});

function messageSamples(): [string, unknown][] {
  const { document, schema } = liveSchema("ReplayMessage");
  return (schema["oneOf"] as LocatedSchema["schema"][]).map((alternative) => {
    const message = sample({ document, schema: alternative }) as Json;
    return [`ReplayMessage ${String(message["type"])}`, message];
  });
}

const BODIES: [string, keyof typeof LIVE_BODIES, unknown][] = [
  ...(["MatchEventPage", "Replay", "Replayability", "Scoreboard"] as const).map(
    (name): [string, keyof typeof LIVE_BODIES, unknown] => [name, name, sample(liveSchema(name))],
  ),
  ...messageSamples().map(([title, message]): [string, keyof typeof LIVE_BODIES, unknown] => [
    title,
    "ReplayMessage",
    message,
  ]),
];

describe("LIVE_BODIES", () => {
  it.each(BODIES)("reads a whole %s", (_title, name, body) => {
    expect(liveSchemaViolations(name, body)).toEqual([]);
    expect(LIVE_BODIES[name](body)).toEqual(body);
  });

  it.each(BODIES)("agrees with the contract on every change to a %s", (_title, name, body) => {
    expect(disagreements(name, mutations(body))).toEqual([]);
  });
});
