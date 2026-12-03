// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { parseProblem } from "./problem";

const EXAMPLES_DIR = fileURLToPath(new URL("../../../contracts/problem/examples/", import.meta.url));

function examples(kind: "valid" | "invalid"): [string, unknown][] {
  const directory = join(EXAMPLES_DIR, kind);
  return readdirSync(directory)
    .filter((name) => name.endsWith(".json"))
    .toSorted()
    .map((name) => [name, JSON.parse(readFileSync(join(directory, name), "utf8"))]);
}

const NOT_FOUND = {
  type: "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/common.not-found.md",
  title: "Not Found",
  status: 404,
  detail: "No resource matches /nowhere.",
  code: "common.not-found",
  traceId: "0af7651916cd43dd8448eb211c80319c",
  instance: "/nowhere",
};

describe("parseProblem", () => {
  it.each(examples("valid"))("accepts the contract example %s as it is", (_name, body) => {
    expect(parseProblem(body)).toEqual({ ok: true, problem: body });
  });

  it.each(examples("invalid"))("rejects the contract example %s", (_name, body) => {
    expect(parseProblem(body)).toMatchObject({ ok: false });
  });

  it("accepts a code that is not in the registry", () => {
    const body = { ...NOT_FOUND, code: "catalog.match-not-found" };

    expect(parseProblem(body)).toEqual({ ok: true, problem: body });
  });

  it.each([
    ["null", null],
    ["a string", "Not Found"],
    ["a number", 404],
    ["undefined", undefined],
  ])("rejects %s as a body", (_name, body) => {
    expect(parseProblem(body)).toMatchObject({ ok: false });
  });

  it.each([
    ["type", { type: "https://example.com/a\u2028b" }],
    ["instance", { instance: "/nowhere\u0085" }],
    ["traceId", { traceId: "0af7651916cd43dd8448eb211c80319" }],
    ["status", { status: 404.5 }],
    ["errors", { errors: [{ pointer: "/name", detail: "must be present" }] }],
  ])("names %s when it breaks the contract", (member, override) => {
    const result = parseProblem({ ...NOT_FOUND, ...override });

    expect(result.ok).toBe(false);
    expect(result.ok ? "" : result.reason).toContain(member);
  });
});
