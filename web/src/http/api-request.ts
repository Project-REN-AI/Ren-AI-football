// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { parseProblem, type ProblemCode } from "../domain/problem";

/** Why a call to a service failed: the ProblemCode to show and, when the service answered, its trace id. */
export interface ApiFailure {
  readonly code: ProblemCode;
  readonly traceId?: string;
}

export type ApiResult<T> =
  { readonly ok: true; readonly value: T } | { readonly ok: false; readonly failure: ApiFailure };

export interface ApiRequest {
  readonly method?: "GET" | "POST";
  /** Sent as JSON. */
  readonly body?: unknown;
  readonly signal?: AbortSignal;
  readonly timeoutMilliseconds: number;
  /** Called when a success body breaks the contract. */
  readonly onContractBreak: () => void;
}

const UNAVAILABLE: ApiResult<never> = {
  ok: false,
  failure: { code: "common.dependency-unavailable" as ProblemCode },
};
const BROKEN: ApiResult<never> = { ok: false, failure: { code: "common.internal-error" as ProblemCode } };

interface Answer {
  readonly ok: boolean;
  readonly text: string;
}

async function answer(
  url: string,
  { method = "GET", body, signal, timeoutMilliseconds }: ApiRequest,
): Promise<Answer | null> {
  const timeout = AbortSignal.timeout(timeoutMilliseconds);
  try {
    const response = await fetch(url, {
      method,
      signal: signal === undefined ? timeout : AbortSignal.any([signal, timeout]),
      ...(body === undefined ? {} : { headers: { "content-type": "application/json" }, body: JSON.stringify(body) }),
    });
    return { ok: response.ok, text: await response.text() };
  } catch {
    return null;
  }
}

/** The JSON value `text` holds, in `body`, or `null` when it is not JSON. */
export function json(text: string): { readonly body: unknown } | null {
  try {
    return { body: JSON.parse(text) as unknown };
  } catch {
    return null;
  }
}

function failure(text: string): ApiResult<never> {
  const decoded = json(text);
  const parsed = decoded === null ? null : parseProblem(decoded.body);
  if (parsed === null || !parsed.ok) return UNAVAILABLE;
  return { ok: false, failure: { code: parsed.problem.code, traceId: parsed.problem.traceId } };
}

/**
 * Calls `url` and reads the success body with `read`, which answers `null` when the body breaks the contract. A
 * Problem answer fails with its ProblemCode; no whole answer, headers and body, within the timeout or before `signal`
 * aborts, or an error answer that is not a Problem, fails with `common.dependency-unavailable`; a success body that
 * breaks the contract fails with `common.internal-error`. Runs in the browser and on the server.
 */
export async function apiRequest<T>(
  url: string,
  read: (body: unknown) => T | null,
  request: ApiRequest,
): Promise<ApiResult<NonNullable<T>>> {
  const received = await answer(url, request);
  if (received === null) return UNAVAILABLE;
  if (!received.ok) return failure(received.text);
  const decoded = json(received.text);
  const value = decoded === null ? null : read(decoded.body);
  if (value === null || value === undefined) {
    request.onContractBreak();
    return BROKEN;
  }
  return { ok: true, value };
}
