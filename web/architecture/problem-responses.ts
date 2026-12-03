// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { parseSync } from "oxc-parser";

export interface ErrorResponseOutsideHelper {
  readonly file: string;
  readonly reason: string;
}

interface Finding {
  readonly start: number;
  readonly reason: string;
}

type Node = Record<string, unknown> & { readonly type: string; readonly start: number };

const PROBLEM_HELPER = "http/problem-response.ts";
const PROBLEM_MEDIA_TYPE = "application/problem+json";
const PROBLEM_WRAPPER = "withProblemHandling";
const HTTP_METHODS = new Set(["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"]);
const RESPONSE_CLASSES = new Set(["Response", "NextResponse"]);

function sourceFiles(directory: string): string[] {
  return readdirSync(directory, { recursive: true, encoding: "utf8" })
    .filter((path) => /\.[cm]?tsx?$/.test(path) && !/\.test\.[cm]?tsx?$/.test(path) && !/(^|\/)testing\//.test(path))
    .toSorted();
}

function isNode(value: unknown): value is Node {
  return typeof value === "object" && value !== null && "type" in value && typeof value.type === "string";
}

function children(node: unknown): unknown[] {
  if (Array.isArray(node)) return node;
  if (typeof node !== "object" || node === null) return [];
  return Object.values(node);
}

function nameOf(node: unknown): string | null {
  if (!isNode(node)) return null;
  if (node.type === "Identifier" && typeof node["name"] === "string") return node["name"];
  if (node.type === "Literal" && typeof node["value"] === "string") return node["value"];
  return null;
}

function errorStatus(node: Node): number | null {
  if (node.type !== "Property" || nameOf(node["key"]) !== "status") return null;
  const value = node["value"];
  if (!isNode(value) || value.type !== "Literal" || typeof value["value"] !== "number") return null;
  return value["value"] >= 400 && value["value"] <= 599 ? value["value"] : null;
}

function writesProblemMediaType(node: Node): boolean {
  if (node.type === "Literal") return typeof node["value"] === "string" && node["value"].includes(PROBLEM_MEDIA_TYPE);
  if (node.type !== "TemplateElement") return false;
  const value = node["value"];
  return (
    typeof value === "object" && value !== null && "raw" in value && String(value.raw).includes(PROBLEM_MEDIA_TYPE)
  );
}

function responseErrorCall(node: Node): string | null {
  if (node.type !== "CallExpression" || !isNode(node["callee"])) return null;
  const callee = node["callee"];
  if (callee.type !== "MemberExpression" || nameOf(callee["property"]) !== "error") return null;
  const owner = nameOf(callee["object"]);
  return owner !== null && RESPONSE_CLASSES.has(owner) ? owner : null;
}

function errorResponses(node: unknown): Finding[] {
  const own: Finding[] = [];
  if (isNode(node)) {
    const status = errorStatus(node);
    if (status !== null) own.push({ start: node.start, reason: `sets the error status ${status}` });
    if (writesProblemMediaType(node)) {
      own.push({ start: node.start, reason: `writes the ${PROBLEM_MEDIA_TYPE} media type` });
    }
    const owner = responseErrorCall(node);
    if (owner !== null) own.push({ start: node.start, reason: `calls ${owner}.error` });
  }
  return [...own, ...children(node).flatMap(errorResponses)];
}

function isWrapped(init: unknown): boolean {
  return isNode(init) && init.type === "CallExpression" && nameOf(init["callee"]) === PROBLEM_WRAPPER;
}

function unwrappedExports(statement: Node): Finding[] {
  if (statement.type !== "ExportNamedDeclaration") return [];
  const declaration = statement["declaration"];
  const exported: { start: number; name: string | null; wrapped: boolean }[] = [];
  if (isNode(declaration) && declaration.type === "FunctionDeclaration") {
    exported.push({ start: declaration.start, name: nameOf(declaration["id"]), wrapped: false });
  }
  if (isNode(declaration) && declaration.type === "VariableDeclaration") {
    for (const declarator of children(declaration["declarations"]).filter(isNode)) {
      exported.push({
        start: declarator.start,
        name: nameOf(declarator["id"]),
        wrapped: isWrapped(declarator["init"]),
      });
    }
  }
  for (const specifier of children(statement["specifiers"]).filter(isNode)) {
    exported.push({ start: specifier.start, name: nameOf(specifier["exported"]), wrapped: false });
  }
  return exported
    .filter(({ name, wrapped }) => name !== null && HTTP_METHODS.has(name) && !wrapped)
    .map(({ start, name }) => ({
      start,
      reason: `exports the route handler ${name ?? ""} without ${PROBLEM_WRAPPER}`,
    }));
}

function findings(file: string, source: string): Finding[] {
  const { program } = parseSync(file, source);
  const isRoute = /(^|\/)route\.[cm]?tsx?$/.test(file);
  const routeFindings = isRoute ? children(program.body).filter(isNode).flatMap(unwrappedExports) : [];
  const responseFindings = file === PROBLEM_HELPER ? [] : errorResponses(program);
  return [...routeFindings, ...responseFindings].toSorted((left, right) => left.start - right.start);
}

/**
 * Lists every place in the sources of `sourceDirectory` that could answer an HTTP error without the
 * Problem helper (`http/problem-response.ts`): an error status literal, the Problem media type, `Response.error`,
 * or a route handler exported without `withProblemHandling`. Test files and `testing/` directories are skipped.
 * Paths in the result are relative to `sourceDirectory`.
 * See ADR-0008
 */
export function findErrorResponsesOutsideProblemHelper(sourceDirectory: string): ErrorResponseOutsideHelper[] {
  return sourceFiles(sourceDirectory).flatMap((file) =>
    findings(file, readFileSync(join(sourceDirectory, file), "utf8")).map(({ reason }) => ({ file, reason })),
  );
}
