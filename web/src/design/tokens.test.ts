// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { contrastRatio } from "./contrast";
import { renderTokensCss } from "./tokens-css";
import {
  COLOR_TOKENS,
  COLORS,
  CONTRAST_EXCEPTIONS,
  CONTRAST_PAIRS,
  MINIMUM_CONTRAST,
  THEMES,
  type ContrastPair,
  type Theme,
} from "./tokens";

const GENERATED_CSS = new URL("../app/tokens.css", import.meta.url);

function isException(theme: Theme, { foreground, background }: ContrastPair): boolean {
  return CONTRAST_EXCEPTIONS.some(
    (exception) =>
      exception.theme === theme && exception.foreground === foreground && exception.background === background,
  );
}

function ratio(theme: Theme, { foreground, background }: ContrastPair): number {
  return contrastRatio(COLORS[theme][foreground], COLORS[theme][background]);
}

const checkedPairs = THEMES.flatMap((theme) =>
  CONTRAST_PAIRS.filter((pair) => !isException(theme, pair)).map((pair) => ({ theme, ...pair })),
);

describe("contrast of the design tokens", () => {
  it.each(checkedPairs)("$theme: $foreground over $background meets WCAG AA for $use", (pair) => {
    expect(ratio(pair.theme, pair)).toBeGreaterThanOrEqual(MINIMUM_CONTRAST[pair.use]);
  });

  it.each(CONTRAST_EXCEPTIONS)(
    "$theme: $foreground over $background is a declared pair still below the minimum ($decision)",
    (exception) => {
      const pair = CONTRAST_PAIRS.find(
        ({ foreground, background }) => foreground === exception.foreground && background === exception.background,
      );
      expect(pair?.use).toBe("graphic");
      expect(ratio(exception.theme, { ...exception, use: "graphic" })).toBeLessThan(MINIMUM_CONTRAST.graphic);
    },
  );

  it("keeps the highlight the same in both themes with dark text over it", () => {
    expect(COLORS.light.highlight).toBe(COLORS.dark.highlight);
    expect(contrastRatio(COLORS.light["highlight-foreground"], COLORS.light.highlight)).toBeGreaterThan(15);
  });

  it("keeps the brand crimson and its line the same in both themes", () => {
    expect([COLORS.dark.brand, COLORS.dark["brand-foreground"]]).toEqual([
      COLORS.light.brand,
      COLORS.light["brand-foreground"],
    ]);
  });
});

describe("generated tokens.css", () => {
  it("is what renderTokensCss produces from tokens.ts (run `bun run tokens`)", () => {
    expect(readFileSync(GENERATED_CSS, "utf8")).toBe(renderTokensCss());
  });

  it("declares every color token for both themes and maps it into the Tailwind theme", () => {
    const css = renderTokensCss();
    for (const token of COLOR_TOKENS) {
      expect(css).toContain(`--color-${token}: var(--${token});`);
      expect(css).toContain(`--${token}: ${COLORS.light[token]};`);
      expect(css).toContain(`--${token}: ${COLORS.dark[token]};`);
    }
  });

  it("follows the system theme unless the root forces light, and lets the root force dark", () => {
    const css = renderTokensCss();
    expect(css).toContain('@media (prefers-color-scheme: dark) {\n  :root:not([data-theme="light"]) {');
    expect(css).toContain(':root[data-theme="dark"] {\n  color-scheme: dark;');
  });

  it("keeps control and row height at 40px under the default density", () => {
    const css = renderTokensCss();
    const root = css.slice(css.indexOf(":root {"));
    const defaults = root.slice(0, root.indexOf("}"));

    expect(defaults).toContain("--control-height: 40px;");
    expect(defaults).toContain("--row-height: 40px;");
  });

  it("sizes text on the 12 to 40px scale, with 14px as the base", () => {
    const sizes = [...renderTokensCss().matchAll(/--text-([\w-]+): (\d+)px;/g)].map(([, name, px]) => [
      name,
      Number(px),
    ]);

    expect(sizes).toEqual([
      ["xs", 12],
      ["sm", 13],
      ["base", 14],
      ["lg", 16],
      ["xl", 20],
      ["2xl", 26],
      ["3xl", 40],
    ]);
  });

  it("raises control and row height to 48px under the comfortable density", () => {
    expect(renderTokensCss()).toContain(
      ':root[data-density="comfortable"] {\n  --control-height: 48px;\n  --row-height: 48px;\n}',
    );
  });

  it("caps the content width with the max-w-content utility", () => {
    expect(renderTokensCss()).toContain("--container-content: 1440px;");
  });

  it("drops the enter motion under prefers-reduced-motion", () => {
    expect(renderTokensCss()).toContain(
      "@media (prefers-reduced-motion: reduce) {\n  :root {\n    --duration-enter: 0ms;\n  }\n}",
    );
  });
});
