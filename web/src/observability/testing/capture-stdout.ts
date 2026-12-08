// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { captureOutput } from "../../testing/capture-output";

/** Silences `process.stdout` and returns a reader of every JSON line written to it since the call. */
export function captureStdoutJsonLines(): () => Record<string, unknown>[] {
  const output = captureOutput(process.stdout);
  return () =>
    output()
      .split("\n")
      .filter((line) => line !== "")
      .map((line) => JSON.parse(line) as Record<string, unknown>);
}
