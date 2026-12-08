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

function dottedName(node: unknown): string | null {
  if (typeof node !== "object" || node === null) return null;
  const type = field(node, "type");
  if (type === "Identifier") {
    const name = field(node, "name");
    return typeof name === "string" ? name : null;
  }
  if (type !== "MemberExpression" || field(node, "computed") === true) return null;
  const object = dottedName(field(node, "object"));
  const property = dottedName(field(node, "property"));
  return object === null || property === null ? null : `${object}.${property}`;
}

function globalName(node: unknown): string | null {
  return dottedName(node)?.replace(GLOBAL_OBJECT, "") ?? null;
}

function platformRead(node: object): string | null {
  const type = field(node, "type");
  if (type === "MemberExpression") {
    const name = globalName(node);
    return name !== null && PLATFORM_CLOCK_AND_RANDOMNESS.has(name) ? name : null;
  }
  if (type === "CallExpression" && globalName(field(node, "callee")) === "Date") return "Date()";
  const args = field(node, "arguments");
  const readsNow = type === "NewExpression" && Array.isArray(args) && args.length === 0;
  return readsNow && globalName(field(node, "callee")) === "Date" ? "new Date()" : null;
}

function nondeterministicReads(node: unknown): string[] {
  if (typeof node !== "object" || node === null) return [];
  if (Array.isArray(node)) return node.flatMap(nondeterministicReads);
  const own = platformRead(node);
  return [...(own === null ? [] : [own]), ...Object.values(node).flatMap(nondeterministicReads)];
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
