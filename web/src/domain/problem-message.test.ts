// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { problemBody, problemExamples, registeredProblemCodes } from "../testing/problem-contract";
import { type Problem, parseProblem } from "./problem";
import { GENERIC_PROBLEM_MESSAGE, problemMessage } from "./problem-message";

function parsed(body: unknown): Problem {
  const result = parseProblem(body);
  if (!result.ok) throw new Error(result.reason);
  return result.problem;
}

const SHOWN_PROBLEMS: [string, Problem][] = [
  ...problemExamples("valid").map(([name, body]): [string, Problem] => [name, parsed(body)]),
  ["an unknown code", parsed(problemBody("example.never-registered"))],
];

describe("problemMessage", () => {
  it("speaks Portuguese for a not-found problem", () => {
    expect(problemMessage(parsed(problemBody("common.not-found")))).toBe("Não encontramos o que você procurou.");
  });

  it("falls back to the generic message for a code it does not know", () => {
    expect(problemMessage(parsed(problemBody("example.never-registered")))).toBe(GENERIC_PROBLEM_MESSAGE);
  });

  it("reads codes from the registry", () => {
    expect(registeredProblemCodes()).toContain("common.internal-error");
  });

  it.each(registeredProblemCodes())("has its own message for the registered code %s", (code) => {
    expect(problemMessage(parsed(problemBody(code)))).not.toBe(GENERIC_PROBLEM_MESSAGE);
  });

  it.each(SHOWN_PROBLEMS)("never shows the detail or the title of %s", (_name, problem) => {
    const message = problemMessage(problem);

    expect([message.includes(problem.detail), message.includes(problem.title)]).toEqual([false, false]);
  });
});
