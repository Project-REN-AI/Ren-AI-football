// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { parseSync } from "oxc-parser";
import { domainSources } from "./domain-sources";

export interface NondeterministicRead {
  readonly file: string;
  readonly api: string;
}

const PLATFORM_CLOCK_AND_RANDOMNESS = new Set([
  "Date.now",
  "performance.now",
  "performance.timeOrigin",
  "process.hrtime",
  "process.uptime",
  "Temporal.Now",
  "Math.random",
  "crypto.randomUUID",
  "crypto.getRandomValues",
]);

const GLOBAL_OBJECT = /^(?:globalThis|window|self|global)\./;

function field(node: object, key: string): unknown {
  return key in node ? (node as Record<string, unknown>)[key] : undefined;
}

function propertyName(node: unknown): string | null {
  if (typeof node !== "object" || node === null) return null;
  const type = field(node, "type");
  const value = field(node, type === "Identifier" ? "name" : "value");
  return (type === "Identifier" || type === "Literal") && typeof value === "string" ? value : null;
}

function dottedName(node: unknown): string | null {
  if (typeof node !== "object" || node === null) return null;
  const type = field(node, "type");
  if (type === "Identifier") return propertyName(node);
  if (type !== "MemberExpression") return null;
  const object = dottedName(field(node, "object"));
  const property = field(node, "property");
  const name = field(node, "computed") === true ? propertyName(property) : dottedName(property);
  return object === null || name === null ? null : `${object}.${name}`;
}

function globalName(node: unknown): string | null {
  return dottedName(node)?.replace(GLOBAL_OBJECT, "") ?? null;
}

function isPlatformRead(name: string | null): name is string {
  return name !== null && PLATFORM_CLOCK_AND_RANDOMNESS.has(name);
}

function destructuredReads(node: object): string[] {
  const pattern = field(node, "id");
  const object = globalName(field(node, "init"));
  if (object === null || typeof pattern !== "object" || pattern === null) return [];
  const properties = field(pattern, "properties");
  if (field(pattern, "type") !== "ObjectPattern" || !Array.isArray(properties)) return [];
  return properties
    .map((property: unknown) =>
      typeof property === "object" && property !== null ? propertyName(field(property, "key")) : null,
    )
    .map((key) => (key === null ? null : `${object}.${key}`))
    .filter(isPlatformRead);
}

function platformReads(node: object): string[] {
  const type = field(node, "type");
  if (type === "MemberExpression") {
    const name = globalName(node);
    return isPlatformRead(name) ? [name] : [];
  }
  if (type === "VariableDeclarator") return destructuredReads(node);
  if (type === "CallExpression" && globalName(field(node, "callee")) === "Date") return ["Date()"];
  const args = field(node, "arguments");
  const readsNow = type === "NewExpression" && Array.isArray(args) && args.length === 0;
  return readsNow && globalName(field(node, "callee")) === "Date" ? ["new Date()"] : [];
}

function nondeterministicReads(node: unknown): string[] {
  if (typeof node !== "object" || node === null) return [];
  if (Array.isArray(node)) return node.flatMap(nondeterministicReads);
  return [...platformReads(node), ...Object.values(node).flatMap(nondeterministicReads)];
}

/**
 * Lists every read of the platform clock or randomness in the non-test sources of `domainDirectory`; the domain
 * takes time through a `Clock` port and randomness through a generator port instead.
 * Paths in the result are relative to `domainDirectory`.
 */
export function findNondeterministicDomainReads(domainDirectory: string): NondeterministicRead[] {
  return domainSources(domainDirectory).flatMap(({ file, source }) =>
    nondeterministicReads(parseSync(file, source).program).map((api) => ({ file, api })),
  );
}
