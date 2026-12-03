// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { vi } from "vitest";

/** Silences `process.stdout` and returns a reader of every JSON line written to it since the call. */
export function captureStdoutJsonLines(): () => Record<string, unknown>[] {
  const write = vi.spyOn(process.stdout, "write").mockImplementation(() => true);
  return () =>
    write.mock.calls
      .map(([chunk]) => String(chunk))
      .join("")
      .split("\n")
      .filter((line) => line !== "")
      .map((line) => JSON.parse(line) as Record<string, unknown>);
}
