// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { isCurrent } from "./navigation";

describe("isCurrent", () => {
  it.each([
    ["/", "/", true],
    ["/", "/partidas", false],
    ["/partidas", "/partidas", true],
    ["/partidas", "/partidas/3788741", true],
    ["/partidas", "/partidas-ao-vivo", false],
    ["/partidas", null, false],
  ])("%s at %s is %s", (href, pathname, current) => {
    expect(isCurrent(href, pathname)).toBe(current);
  });
});
