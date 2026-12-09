// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { contrastRatio } from "./contrast";

describe("contrastRatio", () => {
  it("is 21 for black on white and the same in either order", () => {
    expect(contrastRatio("#000000", "#ffffff")).toBeCloseTo(21, 5);
    expect(contrastRatio("#ffffff", "#000000")).toBeCloseTo(21, 5);
  });

  it("is 1 for a color against itself", () => {
    expect(contrastRatio("#c8102e", "#c8102e")).toBe(1);
  });

  it("matches the WCAG reference values for mid tones", () => {
    expect(contrastRatio("#767676", "#ffffff")).toBeCloseTo(4.54, 2);
    expect(contrastRatio("#c6f432", "#ffffff")).toBeCloseTo(1.28, 2);
  });

  it("accepts upper-case digits", () => {
    expect(contrastRatio("#FFFFFF", "#000000")).toBeCloseTo(21, 5);
  });

  it("rejects anything but #rrggbb", () => {
    expect(() => contrastRatio("#fff", "#000000")).toThrow("not a #rrggbb color: #fff");
    expect(() => contrastRatio("#000000", "#gggggg")).toThrow("not a #rrggbb color: #gggggg");
  });
});
