// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { afterEach, describe, expect, it, vi } from "vitest";
import { captureOutput } from "./capture-output";
import { testSeed } from "./test-seed";

describe("testSeed", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("reads the seed from REN_FOOTBALL_TEST_SEED without printing it", () => {
    const printed = captureOutput(process.stderr);

    expect(testSeed({ REN_FOOTBALL_TEST_SEED: "42" })).toBe(42);
    expect(printed()).toBe("");
  });

  it.each(["", undefined])(
    "draws a seed, prints it and keeps it for the run when REN_FOOTBALL_TEST_SEED is %j",
    (unset) => {
      const printed = captureOutput(process.stderr);
      const env: Record<string, string | undefined> = { REN_FOOTBALL_TEST_SEED: unset };

      const seed = testSeed(env);

      expect(Number.isSafeInteger(seed) && seed > 0).toBe(true);
      expect(env.REN_FOOTBALL_TEST_SEED).toBe(String(seed));
      expect(printed()).toContain(`REN_FOOTBALL_TEST_SEED=${seed}`);
      expect(testSeed(env)).toBe(seed);
      expect(printed().match(/REN_FOOTBALL_TEST_SEED=/g)).toHaveLength(1);
    },
  );

  it.each(["abc", "-1", "1.5", "7 "])("rejects REN_FOOTBALL_TEST_SEED=%j", (value) => {
    expect(() => testSeed({ REN_FOOTBALL_TEST_SEED: value })).toThrow(
      `REN_FOOTBALL_TEST_SEED must be a non-negative integer, got ${JSON.stringify(value)}`,
    );
  });
});
