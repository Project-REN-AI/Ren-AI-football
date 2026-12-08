// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { findNondeterministicDomainReads } from "./domain-determinism";
import { sourceTreeFixture as domainFixture } from "./testing/domain-fixture";

describe("findNondeterministicDomainReads", () => {
  it.each([
    ["const at = Date.now();", "Date.now"],
    ["const at = new Date();", "new Date()"],
    ["const at = Date();", "Date()"],
    ["const tick = performance.now();", "performance.now"],
    ["const origin = performance.timeOrigin;", "performance.timeOrigin"],
    ["const tick = process.hrtime.bigint();", "process.hrtime"],
    ["const up = process.uptime();", "process.uptime"],
    ["const today = Temporal.Now.plainDateISO();", "Temporal.Now"],
    ["const roll = Math.random();", "Math.random"],
    ["const id = crypto.randomUUID();", "crypto.randomUUID"],
    ["const bytes = crypto.getRandomValues(new Uint8Array(4));", "crypto.getRandomValues"],
    ["const roll = globalThis.Math.random();", "Math.random"],
    ['const at = Date["now"]();', "Date.now"],
    ["const { random } = Math;", "Math.random"],
    ["const { now: read } = globalThis.performance;", "performance.now"],
  ])("rejects %s in domain", (statement, api) => {
    const domain = domainFixture({ "match.ts": `export ${statement}\n` });

    expect(findNondeterministicDomainReads(domain)).toEqual([{ file: "match.ts", api }]);
  });

  it("accepts time and randomness that come in through ports", () => {
    const domain = domainFixture({
      "clock.ts": "export interface Clock { now(): Date }\n",
      "kickoff.ts": [
        'import type { Clock } from "./clock";',
        "export const kickoff = (clock: Clock) => new Date(clock.now().getTime() + 60_000);",
        'export const parsed = new Date("2026-12-08T20:00:00Z");',
        "export const floor = Math.floor(2.5);",
        "",
      ].join("\n"),
    });

    expect(findNondeterministicDomainReads(domain)).toEqual([]);
  });

  it("ignores test files in domain", () => {
    const domain = domainFixture({ "match.test.ts": "export const at = Date.now();\n" });

    expect(findNondeterministicDomainReads(domain)).toEqual([]);
  });

  it("finds no platform clock or randomness in the web domain layer", () => {
    const domain = fileURLToPath(new URL("../src/domain", import.meta.url));

    expect(findNondeterministicDomainReads(domain)).toEqual([]);
  });
});
