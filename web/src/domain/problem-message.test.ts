// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { type Problem, parseProblem } from "./problem";
import { GENERIC_PROBLEM_MESSAGE, problemMessage } from "./problem-message";

const CONTRACT_DIR = fileURLToPath(new URL("../../../contracts/problem/", import.meta.url));

function registeredCodes(): string[] {
  const registry = readFileSync(join(CONTRACT_DIR, "codes.yaml"), "utf8");
  return [...registry.matchAll(/^\s*-\s*code:\s*(\S+)\s*$/gm)].map(([, code = ""]) => code);
}

function problem(body: unknown): Problem {
  const result = parseProblem(body);
  if (!result.ok) throw new Error(result.reason);
  return result.problem;
}

function validExamples(): Problem[] {
  const directory = join(CONTRACT_DIR, "examples", "valid");
  return readdirSync(directory)
    .filter((name) => name.endsWith(".json"))
    .map((name) => problem(JSON.parse(readFileSync(join(directory, name), "utf8"))));
}

function problemWith(code: string): Problem {
  return problem({
    type: `https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/${code}.md`,
    title: "Some Title",
    status: 404,
    detail: "Technical detail for developers.",
    code,
    traceId: "0af7651916cd43dd8448eb211c80319c",
    instance: "/somewhere",
  });
}

describe("problemMessage", () => {
  it("speaks Portuguese for a not-found problem", () => {
    expect(problemMessage(problemWith("common.not-found"))).toBe("Não encontramos o que você procurou.");
  });

  it("falls back to the generic message for a code it does not know", () => {
    expect(problemMessage(problemWith("catalog.match-not-found"))).toBe(GENERIC_PROBLEM_MESSAGE);
    expect(GENERIC_PROBLEM_MESSAGE).toBe("Não foi possível concluir a ação. Tente novamente.");
  });

  it.each(registeredCodes())("has its own message for the registered code %s", (code) => {
    expect(problemMessage(problemWith(code))).not.toBe(GENERIC_PROBLEM_MESSAGE);
  });

  it("never shows the detail or the title of a problem", () => {
    for (const example of [...validExamples(), problemWith("catalog.match-not-found")]) {
      const message = problemMessage(example);
      expect(message).not.toContain(example.detail);
      expect(message).not.toContain(example.title);
    }
  });
});
