// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import Ajv2020 from "ajv/dist/2020";
import { describe, expect, it } from "vitest";

const CONTRACT_DIR = fileURLToPath(new URL("../../contracts/problem/", import.meta.url));

function readJson(path: string): unknown {
  return JSON.parse(readFileSync(path, "utf8"));
}

function examples(kind: "valid" | "invalid"): [string, unknown][] {
  const directory = join(CONTRACT_DIR, "examples", kind);
  return readdirSync(directory)
    .filter((name) => name.endsWith(".json"))
    .toSorted()
    .map((name) => [name, readJson(join(directory, name))]);
}

const VALID = examples("valid");
const INVALID = examples("invalid");
const validate = new Ajv2020({ allErrors: true }).compile(readJson(join(CONTRACT_DIR, "schema.json")) as object);

describe("Problem schema", () => {
  it("has examples on both sides", () => {
    expect(VALID.length).toBeGreaterThan(0);
    expect(INVALID.length).toBeGreaterThan(0);
  });

  it.each(VALID)("accepts %s", (_name, body) => {
    validate(body);
    expect(validate.errors ?? []).toEqual([]);
  });

  it.each(INVALID)("rejects %s for a single defect", (_name, body) => {
    expect(validate(body)).toBe(false);
    expect(new Set(validate.errors?.map(({ instancePath }) => instancePath)).size).toBe(1);
  });
});
