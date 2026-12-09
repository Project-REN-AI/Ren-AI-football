// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { cn } from "./cn";

describe("cn", () => {
  it("drops falsy classes and keeps the last utility of a property", () => {
    expect(cn("px-2 text-sm", false, undefined, "px-4")).toBe("text-sm px-4");
  });
});
