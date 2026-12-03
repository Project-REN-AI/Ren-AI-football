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
const PROBLEM_ROUTE = "problemRoute";
const HELPER_SPECIFIER = /(^|\/)http\/problem-response$/;
const HTTP_METHODS: readonly string[] = ["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"];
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

function responseClass(node: Node): string | null {
  const callee = node["callee"];
  if (node.type === "NewExpression") return RESPONSE_CLASSES.has(nameOf(callee) ?? "") ? nameOf(callee) : null;
  if (node.type !== "CallExpression" || !isNode(callee) || callee.type !== "MemberExpression") return null;
  const owner = nameOf(callee["object"]);
  return owner !== null && RESPONSE_CLASSES.has(owner) ? owner : null;
}

function statusFindings(node: Node): Finding[] {
  if (responseClass(node) === null) return [];
  const properties = children(node["arguments"])
    .filter((argument) => isNode(argument) && argument.type === "ObjectExpression")
    .flatMap((argument) => children((argument as Node)["properties"]).filter(isNode))
    .filter((property) => property.type === "Property" && nameOf(property["key"]) === "status");
  return properties.flatMap((property): Finding[] => {
    const value = property["value"];
    if (!isNode(value) || value.type !== "Literal" || typeof value["value"] !== "number") {
      return [{ start: property.start, reason: "sets a status that is not a number literal" }];
    }
    const status = value["value"];
    return status >= 400 && status <= 599 ? [{ start: property.start, reason: `sets the error status ${status}` }] : [];
  });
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
  return nameOf(node["callee"]["property"]) === "error" ? responseClass(node) : null;
}

function errorResponses(node: unknown): Finding[] {
  const own: Finding[] = [];
  if (isNode(node)) {
    own.push(...statusFindings(node));
    if (writesProblemMediaType(node)) {
      own.push({ start: node.start, reason: `writes the ${PROBLEM_MEDIA_TYPE} media type` });
    }
    const owner = responseErrorCall(node);
    if (owner !== null) own.push({ start: node.start, reason: `calls ${owner}.error` });
  }
  return [...own, ...children(node).flatMap(errorResponses)];
}

function helperRouteName(program: Node): string | null {
  for (const statement of children(program["body"]).filter(isNode)) {
    if (statement.type !== "ImportDeclaration" || !isNode(statement["source"])) continue;
    const source = statement["source"]["value"];
    if (typeof source !== "string" || !HELPER_SPECIFIER.test(source)) continue;
    for (const specifier of children(statement["specifiers"]).filter(isNode)) {
      if (specifier.type === "ImportSpecifier" && nameOf(specifier["imported"]) === PROBLEM_ROUTE) {
        return nameOf(specifier["local"]);
      }
    }
  }
  return null;
}

interface ExportedBinding {
  readonly start: number;
  readonly name: string | null;
  readonly fromHelper: boolean;
}

function patternBindings(pattern: Node, fromHelper: boolean): ExportedBinding[] {
  if (pattern.type !== "ObjectPattern") return [{ start: pattern.start, name: nameOf(pattern), fromHelper: false }];
  return children(pattern["properties"])
    .filter(isNode)
    .map((property) => ({ start: property.start, name: nameOf(property["value"]), fromHelper }));
}

function exportedBindings(statement: Node, helper: string | null): ExportedBinding[] {
  if (statement.type !== "ExportNamedDeclaration") return [];
  const declaration = statement["declaration"];
  const specifiers = children(statement["specifiers"])
    .filter(isNode)
    .map((specifier) => ({ start: specifier.start, name: nameOf(specifier["exported"]), fromHelper: false }));
  if (isNode(declaration) && declaration.type === "FunctionDeclaration") {
    return [{ start: declaration.start, name: nameOf(declaration["id"]), fromHelper: false }, ...specifiers];
  }
  if (!isNode(declaration) || declaration.type !== "VariableDeclaration") return specifiers;
  const declared = children(declaration["declarations"])
    .filter(isNode)
    .flatMap((declarator) => {
      const init = declarator["init"];
      const fromHelper =
        helper !== null && isNode(init) && init.type === "CallExpression" && nameOf(init["callee"]) === helper;
      return isNode(declarator["id"]) ? patternBindings(declarator["id"], fromHelper) : [];
    });
  return [...declared, ...specifiers];
}

function routeFindings(program: Node): Finding[] {
  const helper = helperRouteName(program);
  const handlers = children(program["body"])
    .filter(isNode)
    .flatMap((statement) => exportedBindings(statement, helper))
    .filter((binding) => binding.name !== null && HTTP_METHODS.includes(binding.name));
  const outside = handlers
    .filter(({ fromHelper }) => !fromHelper)
    .map(({ start, name }) => ({ start, reason: `exports the route handler ${name ?? ""} outside ${PROBLEM_ROUTE}` }));
  const exported = new Set(handlers.filter(({ fromHelper }) => fromHelper).map(({ name }) => name));
  const missing = HTTP_METHODS.filter((method) => !exported.has(method));
  return missing.length === 0
    ? outside
    : [...outside, { start: Number.POSITIVE_INFINITY, reason: `exports no route handler for ${missing.join(", ")}` }];
}

function findings(file: string, source: string): Finding[] {
  const { program } = parseSync(file, source);
  const isRoute = /(^|\/)route\.[cm]?tsx?$/.test(file);
  const routes = isRoute ? routeFindings(program as unknown as Node) : [];
  const responses = file === PROBLEM_HELPER ? [] : errorResponses(program);
  return [...routes, ...responses].toSorted((left, right) => left.start - right.start);
}

/**
 * Lists every place in the sources of `sourceDirectory` that could answer an HTTP error without the
 * Problem helper (`http/problem-response.ts`): a response status that is an error or not a number literal, the
 * Problem media type, `Response.error`, or a `route.ts` that does not export every HTTP method from `problemRoute`. Test files and `testing/` directories are skipped.
 * Paths in the result are relative to `sourceDirectory`.
 * See ADR-0008
 */
export function findErrorResponsesOutsideProblemHelper(sourceDirectory: string): ErrorResponseOutsideHelper[] {
  return sourceFiles(sourceDirectory).flatMap((file) =>
    findings(file, readFileSync(join(sourceDirectory, file), "utf8")).map(({ reason }) => ({ file, reason })),
  );
}
