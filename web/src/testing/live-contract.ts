// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import Ajv2020, { type ValidateFunction } from "ajv/dist/2020.js";
import { parse } from "yaml";
import { ID, INSTANT } from "../http/contract-reader";

const CONTRACTS_DIR = join(dirname(fileURLToPath(import.meta.url)), "../../../contracts");
const OPENAPI_ID = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/contracts/live/openapi.yaml";

function readContract(path: string): string {
  return readFileSync(join(CONTRACTS_DIR, path), "utf8");
}

export type JsonSchema = Readonly<Record<string, unknown>>;

const MATCH_EVENT = JSON.parse(readContract("live/match-event.schema.json")) as JsonSchema & { readonly $id: string };
const OPENAPI = parse(readContract("live/openapi.yaml")) as JsonSchema;

const ajv = new Ajv2020({ allErrors: true, strict: false, formats: { uuid: ID, "date-time": INSTANT } });
ajv.addSchema(JSON.parse(readContract("problem/schema.json")) as object);
ajv.addSchema(MATCH_EVENT);
ajv.addSchema({ ...OPENAPI, $id: OPENAPI_ID });

export type LiveSchema =
  | "MatchEvent"
  | "MatchEventPage"
  | "Problem"
  | "Replay"
  | "Replayability"
  | "ReplayCreation"
  | "ReplayMessage"
  | "ReplaySpeedChange"
  | "Scoreboard";

function at(document: JsonSchema, pointer: string): JsonSchema {
  return pointer
    .split("/")
    .slice(1)
    .reduce<unknown>((node, token) => (node as JsonSchema)[token], document) as JsonSchema;
}

/** A schema of contracts/live with the document its local references are relative to. */
export interface LocatedSchema {
  readonly document: JsonSchema;
  readonly schema: JsonSchema;
}

/** The schema `name` of contracts/live. */
export function liveSchema(name: LiveSchema): LocatedSchema {
  if (name === "MatchEvent") return { document: MATCH_EVENT, schema: MATCH_EVENT };
  return { document: OPENAPI, schema: at(OPENAPI, `/components/schemas/${name}`) };
}

/** `located`, or the schema of contracts/live it refers to. */
export function dereferenced(located: LocatedSchema): LocatedSchema {
  const { document, schema } = located;
  const reference = schema["$ref"];
  if (typeof reference !== "string") return located;
  if (reference.endsWith("match-event.schema.json")) return liveSchema("MatchEvent");
  return dereferenced({ document, schema: at(document, reference.slice(1)) });
}

function validator(name: LiveSchema): ValidateFunction {
  const validate = ajv.getSchema(name === "MatchEvent" ? MATCH_EVENT.$id : `${OPENAPI_ID}#/components/schemas/${name}`);
  if (validate === undefined) throw new Error(`contracts/live has no schema ${name}`);
  return validate;
}

/** Why `value` breaks the schema `name` of contracts/live; empty when it keeps it. */
export function liveSchemaViolations(name: LiveSchema, value: unknown): string[] {
  const validate = validator(name);
  if (validate(value) === true) return [];
  return (validate.errors ?? []).map(({ instancePath, message = "" }) => `${instancePath} ${message}`);
}

/** `value`, which keeps the schema `name` of contracts/live; throws when it does not. */
export function keepingContract<T>(name: LiveSchema, value: T): T {
  const violations = liveSchemaViolations(name, value);
  if (violations.length > 0) throw new Error(`${name} breaks contracts/live: ${violations.join("; ")}`);
  return value;
}
