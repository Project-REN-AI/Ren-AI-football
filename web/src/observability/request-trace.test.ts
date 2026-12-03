// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { trace } from "@opentelemetry/api";
import { afterEach, beforeAll, describe, expect, it, vi } from "vitest";
import { register } from "../instrumentation";
import { logger } from "./logger";
import { captureStdoutJsonLines } from "./testing/capture-stdout";
import { withRequestTrace } from "./request-trace";

const traceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

describe("withRequestTrace", () => {
  beforeAll(() => {
    register();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("logs inside a route handler with the trace id of the incoming traceparent", async () => {
    const lines = captureStdoutJsonLines();
    const handler = withRequestTrace("/greetings", async () => {
      logger.info("greeting served", { "http.route": "/greetings" });
      return new Response(null, { status: 204 });
    });

    const response = await handler(new Request("http://localhost/greetings?name=ana", { headers: { traceparent } }));

    expect(response.status).toBe(204);
    expect(lines()).toEqual([
      {
        timestamp: expect.stringMatching(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/),
        level: "INFO",
        message: "greeting served",
        service: "web",
        trace_id: "4bf92f3577b34da6a3ce929d0e0e4736",
        span_id: expect.stringMatching(/^(?!00f067aa0ba902b7)[0-9a-f]{16}$/),
        "http.route": "/greetings",
      },
    ]);
  });

  it("starts a new trace when the request carries no traceparent", async () => {
    const lines = captureStdoutJsonLines();
    const handler = withRequestTrace("/greetings", async () => {
      logger.warn("no caller trace");
      return new Response(null, { status: 204 });
    });

    await handler(new Request("http://localhost/greetings"));

    expect(lines()).toEqual([
      expect.objectContaining({
        level: "WARN",
        trace_id: expect.stringMatching(/^(?!0{32})[0-9a-f]{32}$/),
        span_id: expect.stringMatching(/^[0-9a-f]{16}$/),
      }),
    ]);
  });

  it("nests under the span Next.js already started for the request", async () => {
    const lines = captureStdoutJsonLines();
    const handler = withRequestTrace("/greetings", async () => {
      logger.info("greeting served");
      return new Response(null, { status: 204 });
    });

    const nextSpan = await trace.getTracer("next.js").startActiveSpan("GET /greetings", async (span) => {
      await handler(new Request("http://localhost/greetings", { headers: { traceparent } }));
      span.end();
      return span.spanContext();
    });

    expect(lines()).toEqual([
      expect.objectContaining({
        trace_id: nextSpan.traceId,
        span_id: expect.not.stringMatching(nextSpan.spanId),
      }),
    ]);
    expect(nextSpan.traceId).not.toBe("4bf92f3577b34da6a3ce929d0e0e4736");
  });

  it("returns the error of a failing handler to the caller", async () => {
    const handler = withRequestTrace("/greetings", async () => {
      throw new Error("boom");
    });

    await expect(handler(new Request("http://localhost/greetings", { headers: { traceparent } }))).rejects.toThrow(
      "boom",
    );
  });
});
