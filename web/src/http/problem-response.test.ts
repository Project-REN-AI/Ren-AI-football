// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { existsSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { afterEach, beforeAll, describe, expect, it, vi } from "vitest";
import { DomainError } from "../domain/domain-error";
import type { ProblemCode } from "../domain/problem";
import { register } from "../instrumentation";
import { captureStdoutJsonLines } from "../observability/testing/capture-stdout";
import { problemSchemaViolations, registeredProblems } from "../testing/problem-contract";
import { type HttpMethod, problemResponse, problemRoute, type RouteHandler } from "./problem-response";

const TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
const TRACEPARENT = `00-${TRACE_ID}-00f067aa0ba902b7-01`;
const TYPE_BASE = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/";
const LEAKED_CAUSE = "db-internal:5432 refused SELECT name FROM greetings";

class LeakyFailure extends Error {
  override name = "LeakyFailure";
}

function request(path: string, method: HttpMethod = "GET"): Request {
  return new Request(`http://localhost${path}`, { method, headers: { traceparent: TRACEPARENT } });
}

function throwing(thrown: unknown): RouteHandler<unknown> {
  return () => Promise.reject(thrown);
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

describe("problemRoute", () => {
  beforeAll(() => {
    register();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("passes a successful response and the route context through untouched", async () => {
    const { GET } = problemRoute<{ params: Promise<{ id: string }> }>("/matches/[id]", {
      GET: async (_request, { params }) => Response.json({ id: (await params).id }),
    });

    const response = await GET(request("/matches/42"), { params: Promise.resolve({ id: "42" }) });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ id: "42" });
  });

  it("answers an invalid request with a 400 Problem listing the invalid parameter", async () => {
    const lines = captureStdoutJsonLines();
    const { GET } = problemRoute("/greetings", {
      GET: async (incoming) =>
        problemResponse(incoming, {
          code: "common.invalid-request",
          detail: "The request has invalid parameters.",
          errors: [{ parameter: "name", detail: "name is required" }],
        }),
    });

    const response = await GET(request("/greetings?lang=pt"), {});

    const body = await expectRegisteredProblem(response, "common.invalid-request", "/greetings");
    expect(body["detail"]).toBe("The request has invalid parameters.");
    expect(body["errors"]).toEqual([{ parameter: "name", detail: "name is required" }]);
    expect(lines().filter((line) => line["level"] === "ERROR")).toEqual([]);
  });

  it("answers a mapped DomainError with its registered Problem and its detail", async () => {
    const lines = captureStdoutJsonLines();
    const { GET } = problemRoute("/matches/[id]", {
      GET: throwing(new DomainError("common.not-found" as ProblemCode, "No match has id 42.")),
    });

    const response = await GET(request("/matches/42"), {});

    const body = await expectRegisteredProblem(response, "common.not-found", "/matches/42");
    expect(body["detail"]).toBe("No match has id 42.");
    expect(lines().filter((line) => line["level"] === "ERROR")).toEqual([]);
  });

  it("answers a method without handler with a 405 Problem that lists the allowed methods", async () => {
    const { DELETE } = problemRoute("/greetings", {
      GET: async () => Response.json({}),
      POST: async () => Response.json({}),
    });

    const response = await DELETE(request("/greetings?name=ana", "DELETE"), {});

    const body = await expectRegisteredProblem(response, "common.method-not-allowed", "/greetings");
    expect(body["detail"]).toBe("DELETE is not allowed on this resource.");
    expect(response.headers.get("allow")).toBe("GET, HEAD, POST, OPTIONS");
  });

  it("answers HEAD with the GET handler and OPTIONS with the allowed methods", async () => {
    const { HEAD, OPTIONS } = problemRoute("/greetings", { GET: async () => new Response(null, { status: 204 }) });

    const head = await HEAD(request("/greetings", "HEAD"), {});
    const options = await OPTIONS(request("/greetings", "OPTIONS"), {});

    expect(head.status).toBe(204);
    expect(options.status).toBe(204);
    expect(options.headers.get("allow")).toBe("GET, HEAD, OPTIONS");
  });

  it("answers an unexpected failure with a 500 Problem that leaks nothing and logs the cause with the trace id", async () => {
    const lines = captureStdoutJsonLines();
    const { GET } = problemRoute("/greetings", { GET: throwing(new LeakyFailure(LEAKED_CAUSE)) });

    const response = await GET(request("/greetings?token=abc"), {});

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
    const { GET } = problemRoute("/greetings", { GET: throwing(LEAKED_CAUSE) });

    const response = await GET(request("/greetings"), {});

    expect(await response.clone().text()).not.toContain("db-internal");
    await expectRegisteredProblem(response, "common.internal-error", "/greetings");
    expect(lines()).toEqual([
      expect.objectContaining({ level: "ERROR", trace_id: TRACE_ID, "exception.message": LEAKED_CAUSE }),
    ]);
  });

  it.each(["example.never-mapped", "common.method-not-allowed", "common.internal-error"])(
    "answers a DomainError with the unmapped code %s with a 500 Problem and logs its ProblemCode",
    async (code) => {
      const lines = captureStdoutJsonLines();
      const { GET } = problemRoute("/greetings", {
        GET: throwing(new DomainError(code as ProblemCode, "this rule has no problem mapping")),
      });

      const response = await GET(request("/greetings"), {});

      const text = await response.clone().text();
      await expectRegisteredProblem(response, "common.internal-error", "/greetings");
      expect(text).not.toContain("this rule has no problem mapping");
      expect(lines()).toEqual([
        expect.objectContaining({
          level: "ERROR",
          message: "domain error without problem mapping",
          trace_id: TRACE_ID,
          "problem.code": code,
        }),
      ]);
    },
  );
});

describe("problemResponse", () => {
  it("refuses to answer outside a traced request, where it has no trace id", () => {
    expect(() =>
      problemResponse(new Request("http://localhost/greetings"), { code: "common.not-found", detail: "Nothing here." }),
    ).toThrow("problemRoute");
  });
});
