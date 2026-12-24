// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { onTestFinished } from "vitest";

/** Keeps what the test under way writes with `console.error`, in place of printing it, and returns a reader of it. */
export function captureConsoleErrors(): () => string[] {
  const written: string[] = [];
  const original = console.error;
  console.error = (...values: unknown[]) => void written.push(values.map(String).join(" "));
  onTestFinished(() => {
    console.error = original;
  });
  return () => written;
}
