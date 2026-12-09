// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { type Context, context, propagation, SpanStatusCode, trace, type TextMapGetter } from "@opentelemetry/api";

type RouteHandler = (request: Request) => Promise<Response>;

const headerGetter: TextMapGetter<Headers> = {
  keys: (headers) => [...headers.keys()],
  get: (headers, key) => headers.get(key) ?? undefined,
};

const tracer = trace.getTracer("@ren-football/web");

function parentContext(request: Request): Context {
  const active = context.active();
  return trace.getSpan(active) === undefined ? propagation.extract(active, request.headers, headerGetter) : active;
}

/**
 * Runs `handler` inside a span named `<method> <route>`, so every log it writes carries `trace_id` and `span_id`.
 * The span is a child of the span Next.js started for the request or, when there is none, of the W3C
 * `traceparent` the request carries. `route` must be the route template, never the raw path.
 */
export function withRequestTrace(route: string, handler: RouteHandler): RouteHandler {
  return (request) =>
    tracer.startActiveSpan(`${request.method} ${route}`, {}, parentContext(request), async (span) => {
      try {
        return await handler(request);
      } catch (error) {
        span.recordException(error instanceof Error ? error : String(error));
        span.setStatus({ code: SpanStatusCode.ERROR });
        throw error;
      } finally {
        span.end();
      }
    });
}
