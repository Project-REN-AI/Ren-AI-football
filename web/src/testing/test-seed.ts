// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { randomInt } from "node:crypto";

const SEED_VARIABLE = "REN_FOOTBALL_TEST_SEED";

function parseSeed(value: string): number {
  const seed = Number(value);
  if (!/^\d+$/.test(value) || !Number.isSafeInteger(seed)) {
    throw new Error(`${SEED_VARIABLE} must be a non-negative integer, got ${JSON.stringify(value)}`);
  }
  return seed;
}

/**
 * Seed of this test run: `REN_FOOTBALL_TEST_SEED` from `env` when set. Otherwise draws one, writes it back to `env` so the
 * rest of the run shares it, and prints it to stderr so the run can be reproduced.
 * Throws when `REN_FOOTBALL_TEST_SEED` is not a non-negative integer.
 */
export function testSeed(env: Record<string, string | undefined> = process.env): number {
  const given = env[SEED_VARIABLE];
  if (given !== undefined && given !== "") return parseSeed(given);
  const seed = randomInt(1, 2 ** 31);
  env[SEED_VARIABLE] = String(seed);
  process.stderr.write(`${SEED_VARIABLE}=${seed} (drawn; export it to reproduce this run)\n`);
  return seed;
}
