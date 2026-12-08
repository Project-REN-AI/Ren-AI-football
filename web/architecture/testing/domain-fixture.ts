// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { mkdirSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";

/** Writes `files` (paths relative to a fresh temporary root) and returns that root. */
export function sourceTreeFixture(files: Record<string, string>): string {
  const root = mkdtempSync(join(tmpdir(), "domain-fixture-"));
  for (const [path, source] of Object.entries(files)) {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), source);
  }
  return root;
}
