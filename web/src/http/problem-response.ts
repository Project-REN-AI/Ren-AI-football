// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { SpanStatusCode, trace } from "@opentelemetry/api";
import { DomainError } from "../domain/domain-error";
import type { FieldError } from "../domain/problem";
import { logger } from "../observability/logger";
import { withRequestTrace } from "../observability/request-trace";

type RouteHandler = (request: Request) => Promise<Response>;

const PROBLEM_TYPE_BASE = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/";
const PROBLEM_MEDIA_TYPE = "application/problem+json";
const INTERNAL_ERROR_DETAIL = "The server failed to complete the request.";

const REGISTERED_PROBLEMS = {
  "common.internal-error": { status: 500, title: "Internal Error" },
  "common.invalid-request": { status: 400, title: "Invalid Request" },
  "common.not-found": { status: 404, title: "Not Found" },
} as const satisfies Record<string, { status: number; title: string }>;

type RegisteredProblemCode = keyof typeof REGISTERED_PROBLEMS;

/** What a route handler says about a Problem; status, title, type, traceId and instance come from the helper. */
export type ProblemSpec =
  | {
      readonly code: "common.invalid-request";
      readonly detail: string;
      readonly errors?: readonly [FieldError, ...FieldError[]];
    }
  | { readonly code: Exclude<RegisteredProblemCode, "common.invalid-request">; readonly detail: string };

function isRegistered(code: string): code is RegisteredProblemCode {
  return Object.hasOwn(REGISTERED_PROBLEMS, code);
}

function respond(
  request: Request,
  code: RegisteredProblemCode,
  detail: string,
  errors?: readonly FieldError[],
): Response {
  const span = trace.getActiveSpan()?.spanContext();
  if (span === undefined || !trace.isSpanContextValid(span)) {
    throw new Error("problemResponse must run inside a handler wrapped by withProblemHandling");
  }
  const { status, title } = REGISTERED_PROBLEMS[code];
  const body = {
    type: `${PROBLEM_TYPE_BASE}${code}.md`,
    title,
    status,
    detail,
    code,
    traceId: span.traceId,
    instance: new URL(request.url).pathname,
    ...(errors === undefined ? {} : { errors }),
  };
  return new Response(JSON.stringify(body), { status, headers: { "content-type": PROBLEM_MEDIA_TYPE } });
}

/**
 * The only way a route handler answers with an error: a Problem (contracts/problem/schema.json) with media type
 * `application/problem+json`, the `traceId` of the active span and the request path, without query, as `instance`.
 * Must run inside a handler wrapped by `withProblemHandling`; throws otherwise, since there is no trace id to report.
 * See ADR-0008
 */
export function problemResponse(request: Request, problem: ProblemSpec): Response {
  return respond(request, problem.code, problem.detail, "errors" in problem ? problem.errors : undefined);
}

function internalError(request: Request): Response {
  trace.getActiveSpan()?.setStatus({ code: SpanStatusCode.ERROR });
  return respond(request, "common.internal-error", INTERNAL_ERROR_DETAIL);
}

function exceptionAttributes(error: unknown): Record<string, string> {
  if (!(error instanceof Error)) return { "exception.type": typeof error, "exception.message": String(error) };
  return {
    "exception.type": error.name,
    "exception.message": error.message,
    ...(error.stack === undefined ? {} : { "exception.stacktrace": error.stack }),
  };
}

function toProblem(request: Request, error: unknown): Response {
  if (error instanceof DomainError && isRegistered(error.code) && error.code !== "common.internal-error") {
    return respond(request, error.code, error.detail);
  }
  trace.getActiveSpan()?.recordException(error instanceof Error ? error : String(error));
  if (error instanceof DomainError) {
    logger.error("domain error without problem mapping", { "problem.code": error.code, ...exceptionAttributes(error) });
  } else {
    logger.error("unhandled exception", exceptionAttributes(error));
  }
  return internalError(request);
}

/**
 * Wraps a route handler in its request trace and turns what it throws into a Problem: a DomainError with a
 * registered ProblemCode into that Problem, anything else into `common.internal-error`, logged once at `error`
 * with its cause and the request `trace_id`, never exposed in the response.
 * `route` must be the route template, never the raw path.
 */
export function withProblemHandling(route: string, handler: RouteHandler): RouteHandler {
  return withRequestTrace(route, async (request) => {
    try {
      return await handler(request);
    } catch (error) {
      return toProblem(request, error);
    }
  });
}
