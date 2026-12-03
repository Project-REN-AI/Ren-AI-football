// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { SpanStatusCode, trace } from "@opentelemetry/api";
import { DomainError } from "../domain/domain-error";
import type { FieldError } from "../domain/problem";
import { logger } from "../observability/logger";
import { withRequestTrace } from "../observability/request-trace";

/** A Next.js route handler: the request and the route context Next.js passes, such as `params`. */
export type RouteHandler<Context> = (request: Request, context: Context) => Promise<Response>;

export type HttpMethod = "GET" | "HEAD" | "POST" | "PUT" | "PATCH" | "DELETE" | "OPTIONS";

const HTTP_METHODS: readonly HttpMethod[] = ["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"];
const PROBLEM_TYPE_BASE = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/";
const PROBLEM_MEDIA_TYPE = "application/problem+json";
const INTERNAL_ERROR_DETAIL = "The server failed to complete the request.";

const REGISTERED_PROBLEMS = {
  "common.internal-error": { status: 500, title: "Internal Error" },
  "common.invalid-request": { status: 400, title: "Invalid Request" },
  "common.not-found": { status: 404, title: "Not Found" },
  "common.method-not-allowed": { status: 405, title: "Method Not Allowed" },
} as const satisfies Record<string, { status: number; title: string }>;

type RegisteredProblemCode = keyof typeof REGISTERED_PROBLEMS;

/** What a route handler says about a Problem; status, title, type, traceId and instance come from the helper. */
export type ProblemSpec =
  | {
      readonly code: "common.invalid-request";
      readonly detail: string;
      readonly errors?: readonly [FieldError, ...FieldError[]];
    }
  | { readonly code: "common.not-found"; readonly detail: string };

const DOMAIN_ERROR_CODES: ReadonlySet<string> = new Set<ProblemSpec["code"]>([
  "common.invalid-request",
  "common.not-found",
]);

function isMappedDomainCode(code: string): code is ProblemSpec["code"] {
  return DOMAIN_ERROR_CODES.has(code);
}

function respond(
  request: Request,
  code: RegisteredProblemCode,
  detail: string,
  options: { readonly errors?: readonly FieldError[]; readonly headers?: Readonly<Record<string, string>> } = {},
): Response {
  const span = trace.getActiveSpan()?.spanContext();
  if (span === undefined || !trace.isSpanContextValid(span)) {
    throw new Error("problemResponse must run inside a handler of problemRoute");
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
    ...(options.errors === undefined ? {} : { errors: options.errors }),
  };
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...options.headers, "content-type": PROBLEM_MEDIA_TYPE },
  });
}

/**
 * The only way a route handler answers with an error: a Problem (contracts/problem/schema.json) with media type
 * `application/problem+json`, the `traceId` of the active span and the request path, without query, as `instance`.
 * Must run inside a handler of `problemRoute`; throws otherwise, since there is no trace id to report.
 * See ADR-0008
 */
export function problemResponse(request: Request, problem: ProblemSpec): Response {
  return respond(request, problem.code, problem.detail, "errors" in problem ? { errors: problem.errors } : {});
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
  if (error instanceof DomainError && isMappedDomainCode(error.code)) return respond(request, error.code, error.detail);
  const span = trace.getActiveSpan();
  span?.recordException(error instanceof Error ? error : String(error));
  span?.setStatus({ code: SpanStatusCode.ERROR });
  if (error instanceof DomainError) {
    logger.error("domain error without problem mapping", { "problem.code": error.code, ...exceptionAttributes(error) });
  } else {
    logger.error("unhandled exception", exceptionAttributes(error));
  }
  return respond(request, "common.internal-error", INTERNAL_ERROR_DETAIL);
}

function withProblemHandling<Context>(route: string, handler: RouteHandler<Context>): RouteHandler<Context> {
  return (request, context) =>
    withRequestTrace(route, async (traced) => {
      try {
        return await handler(traced, context);
      } catch (error) {
        return toProblem(traced, error);
      }
    })(request);
}

function allowed(handlers: Partial<Record<HttpMethod, unknown>>): string {
  const implemented = new Set(HTTP_METHODS.filter((method) => handlers[method] !== undefined));
  if (implemented.has("GET")) implemented.add("HEAD");
  implemented.add("OPTIONS");
  return HTTP_METHODS.filter((method) => implemented.has(method)).join(", ");
}

function fallback<Context>(method: HttpMethod, allow: string, get?: RouteHandler<Context>): RouteHandler<Context> {
  if (method === "HEAD" && get !== undefined) return get;
  if (method === "OPTIONS") return async () => new Response(null, { status: 204, headers: { allow } });
  return async (request) =>
    respond(request, "common.method-not-allowed", `${request.method} is not allowed on this resource.`, {
      headers: { allow },
    });
}

/**
 * Every route handler of a `route.ts`: each given handler runs in its request trace, and what it throws becomes a
 * Problem — a DomainError with a mapped ProblemCode becomes that Problem, anything else becomes
 * `common.internal-error`, logged once at `error` with its cause and the request `trace_id` and never exposed.
 * A method without a handler answers `common.method-not-allowed` with `Allow`; HEAD falls back to GET and OPTIONS
 * answers 204 with `Allow`. Export all of them: `export const { GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS } = ...`.
 * `route` must be the route template, never the raw path.
 * See ADR-0008
 */
export function problemRoute<Context = unknown>(
  route: string,
  handlers: Partial<Record<HttpMethod, RouteHandler<Context>>>,
): Record<HttpMethod, RouteHandler<Context>> {
  const allow = allowed(handlers);
  const entries = HTTP_METHODS.map((method) => [
    method,
    withProblemHandling(route, handlers[method] ?? fallback(method, allow, handlers.GET)),
  ]);
  return Object.fromEntries(entries) as Record<HttpMethod, RouteHandler<Context>>;
}
