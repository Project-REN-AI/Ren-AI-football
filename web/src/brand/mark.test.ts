// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { COLORS } from "../design/tokens";
import { renderFaviconSvg } from "./mark";

describe("favicon", () => {
  it("is the committed app/icon.svg, so `bun run tokens` keeps it in step", () => {
    expect(readFileSync(new URL("../app/icon.svg", import.meta.url), "utf8")).toBe(renderFaviconSvg());
  });

  it("paints the mark in the light-theme primary, line and highlight colors", () => {
    const svg = renderFaviconSvg();
    const { primary, "primary-foreground": line, highlight } = COLORS.light;

    expect(svg).toContain(`<rect width="24" height="24" fill="${primary}"/>`);
    expect(svg.match(new RegExp(`stroke="${line}"`, "g"))).toHaveLength(2);
    expect(svg).toContain(`fill="${highlight}"/>`);
  });
});
