// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { readdirSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import Ajv2020 from "ajv/dist/2020.js";

const CONTRACT_DIR = join(dirname(fileURLToPath(import.meta.url)), "../../../contracts/problem");

/** Decoded bodies of contracts/problem/examples/<kind>, as [file name, body] pairs sorted by name. */
export function problemExamples(kind: "valid" | "invalid"): [string, unknown][] {
  const directory = join(CONTRACT_DIR, "examples", kind);
  return readdirSync(directory)
    .filter((name) => name.endsWith(".json"))
    .toSorted()
    .map((name) => [name, JSON.parse(readFileSync(join(directory, name), "utf8"))]);
}

export interface RegisteredProblem {
  readonly code: string;
  readonly status: number;
  readonly title: string;
}

/** Every entry of contracts/problem/codes.yaml, in file order. */
export function registeredProblems(): RegisteredProblem[] {
  const registry = readFileSync(join(CONTRACT_DIR, "codes.yaml"), "utf8");
  return [...registry.matchAll(/^\s*-\s*code:\s*(\S+)\s*\n\s*status:\s*(\d+)\s*\n\s*title:\s*(.+?)\s*$/gm)].map(
    ([, code = "", status = "", title = ""]) => ({ code, status: Number(status), title }),
  );
}

/** Every ProblemCode listed in contracts/problem/codes.yaml. */
export function registeredProblemCodes(): string[] {
  const registry = readFileSync(join(CONTRACT_DIR, "codes.yaml"), "utf8");
  return [...registry.matchAll(/^\s*-\s*code:\s*(\S+)\s*$/gm)].map(([, code = ""]) => code);
}

const validateProblem = new Ajv2020({ allErrors: true }).compile(
  JSON.parse(readFileSync(join(CONTRACT_DIR, "schema.json"), "utf8")) as object,
);

/** The violations of contracts/problem/schema.json in `body`, empty when it is a valid Problem. */
export function problemSchemaViolations(body: unknown): string[] {
  validateProblem(body);
  return (validateProblem.errors ?? []).map(({ instancePath, message = "" }) => `${instancePath} ${message}`);
}

/** A well-formed 404 Problem body with `code`, its documentation URL as `type` and the given overrides. */
export function problemBody(code: string, overrides: Record<string, unknown> = {}): Record<string, unknown> {
  return {
    type: `https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/${code}.md`,
    title: "Not Found",
    status: 404,
    detail: "No resource matches /nowhere.",
    code,
    traceId: "0af7651916cd43dd8448eb211c80319c",
    instance: "/nowhere",
    ...overrides,
  };
}
