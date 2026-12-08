// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { expect } from "vitest";

const { testPath } = expect.getState();

if (testPath?.endsWith(".feature")) {
  await import("./greeting.steps");
}
