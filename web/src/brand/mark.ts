// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { COLORS } from "../design/tokens";

/** Geometry of the "shot trajectory" mark on a 24×24 grid: the dashed trail, the goal frame and the ball. */
export const MARK = {
  viewBox: "0 0 24 24",
  trail: { d: "M4.5 19C7 9 12 5.5 17 8", strokeWidth: 1.6, dash: "2 2" },
  goal: { d: "M15 4.5h5.5v9", strokeWidth: 1.8 },
  ball: { cx: 17.2, cy: 8.4, r: 2.4 },
} as const;

/** The favicon: the mark in the brand colors of the tokens, the same in both themes, as a standalone SVG document. */
export function renderFaviconSvg(): string {
  const { brand, "brand-foreground": line, highlight } = COLORS.light;
  const { viewBox, trail, goal, ball } = MARK;
  return [
    `<svg xmlns="http://www.w3.org/2000/svg" viewBox="${viewBox}">`,
    `  <rect width="24" height="24" fill="${brand}"/>`,
    `  <path d="${trail.d}" fill="none" stroke="${line}" stroke-width="${trail.strokeWidth}" stroke-dasharray="${trail.dash}"/>`,
    `  <path d="${goal.d}" fill="none" stroke="${line}" stroke-width="${goal.strokeWidth}"/>`,
    `  <circle cx="${ball.cx}" cy="${ball.cy}" r="${ball.r}" fill="${highlight}"/>`,
    "</svg>",
    "",
  ].join("\n");
}
