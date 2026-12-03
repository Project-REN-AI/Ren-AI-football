// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { existsSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { afterEach, beforeAll, describe, expect, it, vi } from "vitest";
import { DomainError } from "../domain/domain-error";
import type { ProblemCode } from "../domain/problem";
import { register } from "../instrumentation";
import { captureStdoutJsonLines } from "../observability/testing/capture-stdout";
import { problemSchemaViolations, registeredProblems } from "../testing/problem-contract";
import { problemResponse, withProblemHandling } from "./problem-response";

const TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
const TRACEPARENT = `00-${TRACE_ID}-00f067aa0ba902b7-01`;
const TYPE_BASE = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/";
const LEAKED_CAUSE = "db-internal:5432 refused SELECT name FROM greetings";

class LeakyFailure extends Error {
  override name = "LeakyFailure";
}

function get(path: string): Request {
  return new Request(`http://localhost${path}`, { headers: { traceparent: TRACEPARENT } });
}

async function expectRegisteredProblem(
  response: Response,
  code: string,
  instance: string,
): Promise<Record<string, unknown>> {
  const body = (await response.json()) as Record<string, unknown>;
  const registered = registeredProblems().find((entry) => entry.code === code);
  expect(response.headers.get("content-type")).toBe("application/problem+json");
  expect(problemSchemaViolations(body)).toEqual([]);
  expect(registered).toBeDefined();
  expect(body).toMatchObject({
    type: `${TYPE_BASE}${code}.md`,
    title: registered?.title,
    status: registered?.status,
    code,
    traceId: TRACE_ID,
    instance,
  });
  expect(response.status).toBe(registered?.status);
  expect(existsSync(fileURLToPath(new URL(`../../../docs/problems/${code}.md`, import.meta.url)))).toBe(true);
  return body;
}

describe("withProblemHandling", () => {
  beforeAll(() => {
    register();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("passes a successful response through untouched", async () => {
    const handler = withProblemHandling("/greetings", async () => Response.json({ greeting: "Olá, Ana" }));

    const response = await handler(get("/greetings?name=Ana"));

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ greeting: "Olá, Ana" });
  });

  it("answers an invalid request with a 400 Problem listing the invalid parameter", async () => {
    const lines = captureStdoutJsonLines();
    const handler = withProblemHandling("/greetings", async (request) =>
      problemResponse(request, {
        code: "common.invalid-request",
        detail: "The request has invalid parameters.",
        errors: [{ parameter: "name", detail: "name is required" }],
      }),
    );

    const response = await handler(get("/greetings?lang=pt"));

    const body = await expectRegisteredProblem(response, "common.invalid-request", "/greetings");
    expect(body["detail"]).toBe("The request has invalid parameters.");
    expect(body["errors"]).toEqual([{ parameter: "name", detail: "name is required" }]);
    expect(lines().filter((line) => line["level"] === "ERROR")).toEqual([]);
  });

  it("answers a mapped DomainError with its registered Problem and its detail", async () => {
    const lines = captureStdoutJsonLines();
    const handler = withProblemHandling("/matches/[id]", async () => {
      throw new DomainError("common.not-found" as ProblemCode, "No match has id 42.");
    });

    const response = await handler(get("/matches/42"));

    const body = await expectRegisteredProblem(response, "common.not-found", "/matches/42");
    expect(body["detail"]).toBe("No match has id 42.");
    expect(lines().filter((line) => line["level"] === "ERROR")).toEqual([]);
  });

  it("answers an unexpected failure with a 500 Problem that leaks nothing and logs the cause with the trace id", async () => {
    const lines = captureStdoutJsonLines();
    const handler = withProblemHandling("/greetings", async () => {
      throw new LeakyFailure(LEAKED_CAUSE);
    });

    const response = await handler(get("/greetings?token=abc"));

    const text = await response.clone().text();
    const body = await expectRegisteredProblem(response, "common.internal-error", "/greetings");
    expect(body["detail"]).toBe("The server failed to complete the request.");
    expect(text).not.toContain("db-internal");
    expect(text).not.toContain("LeakyFailure");
    expect(text).not.toContain("token");
    expect(lines()).toEqual([
      expect.objectContaining({
        level: "ERROR",
        message: "unhandled exception",
        trace_id: TRACE_ID,
        "exception.type": "LeakyFailure",
        "exception.message": LEAKED_CAUSE,
        "exception.stacktrace": expect.stringContaining("problem-response.test.ts"),
      }),
    ]);
  });

  it("answers a thrown value that is not an Error with a 500 Problem and logs it", async () => {
    const lines = captureStdoutJsonLines();
    const handler = withProblemHandling("/greetings", async () => {
      throw LEAKED_CAUSE as unknown as Error;
    });

    const response = await handler(get("/greetings"));

    expect(await response.clone().text()).not.toContain("db-internal");
    await expectRegisteredProblem(response, "common.internal-error", "/greetings");
    expect(lines()).toEqual([
      expect.objectContaining({ level: "ERROR", trace_id: TRACE_ID, "exception.message": LEAKED_CAUSE }),
    ]);
  });

  it("answers a DomainError without mapping with a 500 Problem and logs its ProblemCode", async () => {
    const lines = captureStdoutJsonLines();
    const handler = withProblemHandling("/greetings", async () => {
      throw new DomainError("example.never-mapped" as ProblemCode, "this rule has no problem mapping");
    });

    const response = await handler(get("/greetings"));

    const text = await response.clone().text();
    await expectRegisteredProblem(response, "common.internal-error", "/greetings");
    expect(text).not.toContain("never-mapped");
    expect(text).not.toContain("this rule has no problem mapping");
    expect(lines()).toEqual([
      expect.objectContaining({
        level: "ERROR",
        message: "domain error without problem mapping",
        trace_id: TRACE_ID,
        "problem.code": "example.never-mapped",
      }),
    ]);
  });
});

describe("problemResponse", () => {
  it("refuses to answer outside a traced request, where it has no trace id", () => {
    expect(() =>
      problemResponse(new Request("http://localhost/greetings"), { code: "common.not-found", detail: "Nothing here." }),
    ).toThrow("withProblemHandling");
  });
});
