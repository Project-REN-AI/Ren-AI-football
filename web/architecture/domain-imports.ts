// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { dirname, join, normalize } from "node:path";
import { parseSync } from "oxc-parser";
import { domainSources } from "./domain-sources";

export interface ForbiddenImport {
  readonly file: string;
  readonly specifier: string;
}

function stringLiteral(node: unknown): string | null {
  if (typeof node !== "object" || node === null) return null;
  return "type" in node && node.type === "Literal" && "value" in node && typeof node.value === "string"
    ? node.value
    : null;
}

export interface ModuleRequest {
  readonly specifier: string;
  readonly literal: boolean;
}

function request(source: string, node: unknown): ModuleRequest | null {
  if (typeof node !== "object" || node === null) return null;
  const literal = stringLiteral(node);
  if (literal !== null) return { specifier: literal, literal: true };
  if (!("start" in node) || !("end" in node) || typeof node.start !== "number" || typeof node.end !== "number") {
    return null;
  }
  return { specifier: source.slice(node.start, node.end), literal: false };
}

function commonJsRequest(source: string, node: object): ModuleRequest | null {
  if (!("type" in node)) return null;
  if (node.type === "CallExpression" && "callee" in node && "arguments" in node && Array.isArray(node.arguments)) {
    const callee = node.callee;
    const isRequire = typeof callee === "object" && callee !== null && "name" in callee && callee.name === "require";
    return isRequire ? request(source, node.arguments[0]) : null;
  }
  if (node.type === "TSExternalModuleReference" && "expression" in node) return request(source, node.expression);
  return null;
}

function commonJsRequests(source: string, node: unknown): ModuleRequest[] {
  if (typeof node !== "object" || node === null) return [];
  if (Array.isArray(node)) return node.flatMap((child) => commonJsRequests(source, child));
  const own = commonJsRequest(source, node);
  return [...(own === null ? [] : [own]), ...Object.values(node).flatMap((child) => commonJsRequests(source, child))];
}

/**
 * Every module `source` imports, re-exports, imports dynamically or requires. A request whose argument is not a
 * string literal (a variable, a template with expressions) is `literal: false` and carries the argument's source text.
 */
export function moduleRequests(file: string, source: string): ModuleRequest[] {
  const { module, program } = parseSync(file, source);
  const dynamic = module.dynamicImports.map(({ moduleRequest }): ModuleRequest => {
    const expression = source.slice(moduleRequest.start, moduleRequest.end);
    return /^(["'`])[^"'`$]*\1$/.test(expression)
      ? { specifier: expression.slice(1, -1), literal: true }
      : { specifier: expression, literal: false };
  });
  const literal = (specifier: string): ModuleRequest => ({ specifier, literal: true });
  return [
    ...module.staticImports.map((entry) => literal(entry.moduleRequest.value)),
    ...module.staticExports.flatMap((entry) =>
      entry.entries.flatMap((item) => (item.moduleRequest === null ? [] : [literal(item.moduleRequest.value)])),
    ),
    ...dynamic,
    ...commonJsRequests(source, program),
  ];
}

function staysInDomain(file: string, specifier: string): boolean {
  if (!specifier.startsWith("./") && !specifier.startsWith("../")) return false;
  const resolved = normalize(join(dirname(file), specifier));
  return resolved !== ".." && !resolved.startsWith("../");
}

/**
 * Lists every import in the non-test sources of `domainDirectory` that leaves the domain layer.
 * Paths in the result are relative to `domainDirectory`.
 */
export function findForbiddenDomainImports(domainDirectory: string): ForbiddenImport[] {
  return domainSources(domainDirectory).flatMap(({ file, source }) =>
    moduleRequests(file, source)
      .map(({ specifier }) => specifier)
      .filter((specifier) => !staysInDomain(file, specifier))
      .map((specifier) => ({ file, specifier })),
  );
}
