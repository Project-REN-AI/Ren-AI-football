// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

export type ProblemCode = string & { readonly __brand: "ProblemCode" };

export type FieldError =
  { readonly detail: string; readonly pointer: string } | { readonly detail: string; readonly parameter: string };

export interface Problem {
  readonly type: string;
  readonly title: string;
  readonly status: number;
  readonly detail: string;
  readonly code: ProblemCode;
  readonly traceId: string;
  readonly instance: string;
  readonly errors?: readonly FieldError[];
}

export type ProblemParseResult =
  { readonly ok: true; readonly problem: Problem } | { readonly ok: false; readonly reason: string };

const URI = /^[A-Za-z][A-Za-z0-9+.-]*:.+$/;
const PROBLEM_CODE = /^[a-z][a-z0-9-]*\.[a-z][a-z0-9-]*$/;
const TRACE_ID = /^[0-9a-f]{32}$/;
const ZERO_TRACE_ID = "0".repeat(32);
const ABSOLUTE_PATH = /^\/[^?#]*$/;
const JSON_POINTER = /^(\/([^~/]|~[01])*)*$/;
const SPACE = 0x20;
const DELETE = 0x7f;
const LINE_BREAKS = new Set([0x85, 0x2028, 0x2029]);

const PROBLEM_MEMBERS = new Set(["type", "title", "status", "detail", "code", "traceId", "instance", "errors"]);
const FIELD_ERROR_MEMBERS = new Set(["detail", "pointer", "parameter"]);

class ContractViolation extends Error {}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function rejectExtraMembers(record: Record<string, unknown>, allowed: ReadonlySet<string>, where: string): void {
  const extra = Object.keys(record).find((key) => !allowed.has(key));
  if (extra !== undefined) throw new ContractViolation(`${where} has the unexpected member ${extra}`);
}

function requireText(record: Record<string, unknown>, member: string, where = member): string {
  const value = record[member];
  if (typeof value !== "string" || value.length === 0)
    throw new ContractViolation(`${where} must be a non-empty string`);
  return value;
}

function hasBlankOrControl(value: string): boolean {
  return Array.from({ length: value.length }, (_, index) => value.charCodeAt(index)).some(
    (unit) => unit <= SPACE || unit === DELETE || LINE_BREAKS.has(unit),
  );
}

function requireMatch(value: string, pattern: RegExp, member: string): string {
  if (!pattern.test(value) || hasBlankOrControl(value)) throw new ContractViolation(`${member} is malformed`);
  return value;
}

function status(record: Record<string, unknown>): number {
  const value = record["status"];
  if (typeof value !== "number" || !Number.isInteger(value) || value < 400 || value > 599) {
    throw new ContractViolation("status must be an integer from 400 to 599");
  }
  return value;
}

function traceId(record: Record<string, unknown>): string {
  const value = requireMatch(requireText(record, "traceId"), TRACE_ID, "traceId");
  if (value === ZERO_TRACE_ID) throw new ContractViolation("traceId must not be all zeros");
  return value;
}

function fieldError(item: unknown, index: number): FieldError {
  const where = `errors[${index}]`;
  if (!isRecord(item)) throw new ContractViolation(`${where} must be an object`);
  rejectExtraMembers(item, FIELD_ERROR_MEMBERS, where);
  const detail = requireText(item, "detail", `${where}.detail`);
  const hasPointer = item["pointer"] !== undefined;
  if (hasPointer === (item["parameter"] !== undefined)) {
    throw new ContractViolation(`${where} must have exactly one of pointer or parameter`);
  }
  if (hasPointer) {
    const pointer = item["pointer"];
    if (typeof pointer !== "string" || !JSON_POINTER.test(pointer)) {
      throw new ContractViolation(`${where}.pointer must be a JSON Pointer`);
    }
    return { detail, pointer };
  }
  return { detail, parameter: requireText(item, "parameter", `${where}.parameter`) };
}

function fieldErrors(record: Record<string, unknown>, statusCode: number): readonly FieldError[] | undefined {
  const value = record["errors"];
  if (value === undefined) return undefined;
  if (statusCode !== 400) throw new ContractViolation("errors is only allowed with status 400");
  if (!Array.isArray(value) || value.length === 0) throw new ContractViolation("errors must be a non-empty array");
  return value.map(fieldError);
}

function toProblem(body: unknown): Problem {
  if (!isRecord(body)) throw new ContractViolation("body must be a JSON object");
  rejectExtraMembers(body, PROBLEM_MEMBERS, "body");
  const statusCode = status(body);
  const errors = fieldErrors(body, statusCode);
  return {
    type: requireMatch(requireText(body, "type"), URI, "type"),
    title: requireText(body, "title"),
    status: statusCode,
    detail: requireText(body, "detail"),
    code: requireMatch(requireText(body, "code"), PROBLEM_CODE, "code") as ProblemCode,
    traceId: traceId(body),
    instance: requireMatch(requireText(body, "instance"), ABSOLUTE_PATH, "instance"),
    ...(errors === undefined ? {} : { errors }),
  };
}

/**
 * Reads an already JSON-decoded error body as a Problem that follows contracts/problem/schema.json.
 * Accepts any well-formed ProblemCode, registered or not; rejects anything else that breaks the contract,
 * with a reason meant for developers, never for the screen.
 * See ADR-0008
 */
export function parseProblem(body: unknown): ProblemParseResult {
  try {
    return { ok: true, problem: toProblem(body) };
  } catch (error) {
    if (error instanceof ContractViolation) return { ok: false, reason: error.message };
    throw error;
  }
}
