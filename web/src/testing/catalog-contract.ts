// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import Ajv2020 from "ajv/dist/2020";
import { parse } from "yaml";

const CONTRACTS_DIR = join(dirname(fileURLToPath(import.meta.url)), "../../../contracts");
const OPENAPI_ID = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/contracts/catalog/openapi.yaml";

function readContract(path: string): string {
  return readFileSync(join(CONTRACTS_DIR, path), "utf8");
}

const OPENAPI = parse(readContract("catalog/openapi.yaml")) as Record<string, unknown>;
const ajv = new Ajv2020({ allErrors: true, strict: false, validateFormats: false });
ajv.addSchema(JSON.parse(readContract("problem/schema.json")) as object);
ajv.addSchema({ ...OPENAPI, $id: OPENAPI_ID });

/** The operationId of every public GET operation of contracts/catalog that the web reads. */
export const CATALOG_OPERATIONS = [
  "listCompetitions",
  "getCompetition",
  "listCompetitionSeasons",
  "getSeason",
  "listSeasonMatches",
  "listSeasonTeams",
  "getTeam",
  "getMatch",
  "listTeamSquad",
  "getPlayer",
  "listPlayerSquads",
] as const;

export type CatalogOperation = (typeof CATALOG_OPERATIONS)[number];

function escape(token: string): string {
  return token.replaceAll("~", "~0").replaceAll("/", "~1");
}

function at(pointer: string): unknown {
  return pointer
    .split("/")
    .slice(1)
    .map((token) => token.replaceAll("~1", "/").replaceAll("~0", "~"))
    .reduce<unknown>((node, token) => (node as Record<string, unknown> | undefined)?.[token], OPENAPI);
}

function operationPath(operation: CatalogOperation): string {
  const paths = OPENAPI["paths"] as Record<string, { get?: { operationId?: string } }>;
  const path = Object.keys(paths).find((candidate) => paths[candidate]?.get?.operationId === operation);
  if (path === undefined) throw new Error(`contracts/catalog has no GET operation ${operation}`);
  return path;
}

function mediaTypePointer(operation: CatalogOperation, status: number): string {
  const pointer = `/paths/${escape(operationPath(operation))}/get/responses/${status}`;
  const response = at(pointer) as { $ref?: string } | undefined;
  if (response === undefined) throw new Error(`${operation} does not document status ${status}`);
  const resolved = response.$ref === undefined ? pointer : response.$ref.slice(1);
  const mediaType = status < 400 ? "application/json" : "application/problem+json";
  return `${resolved}/content/${escape(mediaType)}`;
}

/** The path template of the GET operation, such as `/competitions/{id}`. */
export function catalogPath(operation: CatalogOperation): string {
  return operationPath(operation);
}

/** The examples contracts/catalog gives for the response of `operation` with `status`, as [name, body] pairs. */
export function catalogExamples(operation: CatalogOperation, status: number): [string, unknown][] {
  const examples = (at(`${mediaTypePointer(operation, status)}/examples`) ?? {}) as Record<string, { value: unknown }>;
  return Object.entries(examples).map(([name, { value }]) => [name, value]);
}

/** Why `body` breaks the schema of the response of `operation` with `status`; empty when it keeps it. */
export function catalogSchemaViolations(operation: CatalogOperation, status: number, body: unknown): string[] {
  const validate = ajv.getSchema(`${OPENAPI_ID}#${mediaTypePointer(operation, status)}/schema`);
  if (validate === undefined) throw new Error(`no schema for ${operation} ${status}`);
  if (validate(body) === true) return [];
  return (validate.errors ?? []).map(({ instancePath, message = "" }) => `${instancePath} ${message}`);
}

/** The body of the example `name` that contracts/catalog gives for `operation` with `status`. */
export function catalogExample(operation: CatalogOperation, name: string, status = 200): Record<string, unknown> {
  const found = catalogExamples(operation, status).find(([candidate]) => candidate === name);
  if (found === undefined) throw new Error(`contracts/catalog has no example ${name} for ${operation} ${status}`);
  return found[1] as Record<string, unknown>;
}
