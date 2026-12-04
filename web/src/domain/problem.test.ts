// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { problemBody, problemExamples } from "../testing/problem-contract";
import { parseProblem } from "./problem";

describe("parseProblem", () => {
  it.each(problemExamples("valid"))("accepts the contract example %s as it is", (_name, body) => {
    expect(parseProblem(body)).toEqual({ ok: true, problem: body });
  });

  it.each(problemExamples("invalid"))("rejects the contract example %s", (_name, body) => {
    expect(parseProblem(body)).toMatchObject({ ok: false });
  });

  it("accepts a code that is not in the registry", () => {
    const body = problemBody("catalog.match-not-found");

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
    ["type", { type: "https://example.com/a b" }],
    ["instance", { instance: "/nowhere\u0085" }],
    ["traceId", { traceId: "0af7651916cd43dd8448eb211c80319" }],
    ["status", { status: 404.5 }],
    ["errors", { errors: [{ pointer: "/name", detail: "must be present" }] }],
  ])("names %s when it breaks the contract", (member, overrides) => {
    expect(parseProblem(problemBody("common.not-found", overrides))).toMatchObject({
      ok: false,
      reason: expect.stringContaining(member),
    });
  });
});
