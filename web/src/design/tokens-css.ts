// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import {
  COLOR_TOKENS,
  COLORS,
  CONTENT_MAX_WIDTH,
  CONTROL_HEIGHT,
  ENTER_MOTION,
  FONT_STACKS,
  RADIUS,
  TEXT_SIZES,
  type Theme,
} from "./tokens";

const LICENSE = "/* SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0 */";

function block(selector: string, declarations: readonly string[], indent = ""): string {
  const body = declarations.map((declaration) => `${indent}  ${declaration};`).join("\n");
  return `${indent}${selector} {\n${body}\n${indent}}`;
}

function themeColors(theme: Theme): string[] {
  return [`color-scheme: ${theme}`, ...COLOR_TOKENS.map((token) => `--${token}: ${COLORS[theme][token]}`)];
}

function controlSizes(height: string): string[] {
  return [`--control-height: ${height}`, `--row-height: ${height}`];
}

/**
 * The CSS of web/src/app/tokens.css: Tailwind theme mapping, light colors on :root, dark colors under
 * prefers-color-scheme unless data-theme="light", and data-theme / data-density overrides on the root element.
 */
export function renderTokensCss(): string {
  return [
    LICENSE,
    block("@theme inline", [
      ...COLOR_TOKENS.map((token) => `--color-${token}: var(--${token})`),
      ...Object.entries(FONT_STACKS).map(([name, stack]) => `--font-${name}: ${stack}`),
      ...["sm", "md", "lg", "xl"].map((size) => `--radius-${size}: var(--radius)`),
      "--spacing-control: var(--control-height)",
      "--spacing-row: var(--row-height)",
      `--ease-spring: ${ENTER_MOTION.easing}`,
    ]),
    block("@theme", [
      ...Object.entries(TEXT_SIZES).map(([name, size]) => `--text-${name}: ${size}`),
      `--container-content: ${CONTENT_MAX_WIDTH}`,
    ]),
    block(":root", [
      `--radius: ${RADIUS}`,
      ...controlSizes(CONTROL_HEIGHT.default),
      `--duration-enter: ${ENTER_MOTION.duration}`,
      ...themeColors("light"),
    ]),
    block(':root[data-density="comfortable"]', controlSizes(CONTROL_HEIGHT.comfortable)),
    `@media (prefers-color-scheme: dark) {\n${block(':root:not([data-theme="light"])', themeColors("dark"), "  ")}\n}`,
    block(':root[data-theme="dark"]', themeColors("dark")),
    `@media (prefers-reduced-motion: reduce) {\n${block(":root", ["--duration-enter: 0ms"], "  ")}\n}`,
  ]
    .join("\n\n")
    .concat("\n");
}
