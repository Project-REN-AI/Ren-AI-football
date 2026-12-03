// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { beforeAll, describe, expect, it } from "vitest";
import { register } from "../../../instrumentation";
import { problemSchemaViolations } from "../../../testing/problem-contract";
import { DELETE, GET, HEAD, OPTIONS, PATCH, POST, PUT } from "./route";

const TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
const TRACEPARENT = `00-${TRACE_ID}-00f067aa0ba902b7-01`;

describe("unknown API route", () => {
  beforeAll(() => {
    register();
  });

  it.each([
    ["GET", GET],
    ["HEAD", HEAD],
    ["POST", POST],
    ["PUT", PUT],
    ["PATCH", PATCH],
    ["DELETE", DELETE],
    ["OPTIONS", OPTIONS],
  ] as const)("answers %s with a 404 Problem", async (method, handler) => {
    const request = new Request("http://localhost/api/nowhere/42?token=abc", {
      method,
      headers: { traceparent: TRACEPARENT },
    });

    const response = await handler(request, { params: Promise.resolve({ path: ["nowhere", "42"] }) });

    const body: unknown = await response.json();
    expect(response.status).toBe(404);
    expect(response.headers.get("content-type")).toBe("application/problem+json");
    expect(problemSchemaViolations(body)).toEqual([]);
    expect(body).toMatchObject({
      code: "common.not-found",
      detail: "No API route matches the request path.",
      traceId: TRACE_ID,
      instance: "/api/nowhere/42",
    });
  });

  it("answers the bare API root with a 404 Problem", async () => {
    const request = new Request("http://localhost/api", { headers: { traceparent: TRACEPARENT } });

    const response = await GET(request, { params: Promise.resolve({}) });

    expect(response.status).toBe(404);
    expect(await response.json()).toMatchObject({
      code: "common.not-found",
      traceId: TRACE_ID,
      instance: "/api",
    });
  });
});
