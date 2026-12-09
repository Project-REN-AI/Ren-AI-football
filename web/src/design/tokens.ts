// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { HexColor } from "./contrast";

export const THEMES = ["light", "dark"] as const;
export type Theme = (typeof THEMES)[number];

export const COLOR_TOKENS = [
  "background",
  "foreground",
  "card",
  "card-foreground",
  "popover",
  "popover-foreground",
  "primary",
  "primary-foreground",
  "secondary",
  "secondary-foreground",
  "muted",
  "muted-foreground",
  "accent",
  "accent-foreground",
  "border",
  "input",
  "ring",
  "highlight",
  "highlight-foreground",
  "brand",
  "brand-foreground",
  "destructive",
  "destructive-foreground",
  "destructive-soft",
  "destructive-soft-foreground",
  "warning",
  "warning-foreground",
  "warning-soft",
  "warning-soft-foreground",
  "success",
  "success-foreground",
  "success-soft",
  "success-soft-foreground",
  "info",
  "info-foreground",
  "info-soft",
  "info-soft-foreground",
  "chart-1",
  "chart-2",
  "chart-3",
  "chart-4",
  "chart-5",
  "chart-6",
  "chart-7",
  "chart-8",
] as const;
export type ColorToken = (typeof COLOR_TOKENS)[number];

/** Every color of the web, per theme. See ADR-0017. */
export const COLORS: Readonly<Record<Theme, Readonly<Record<ColorToken, HexColor>>>> = {
  light: {
    background: "#ffffff",
    foreground: "#18181b",
    card: "#ffffff",
    "card-foreground": "#18181b",
    popover: "#ffffff",
    "popover-foreground": "#18181b",
    primary: "#c8102e",
    "primary-foreground": "#ffffff",
    secondary: "#f4f4f5",
    "secondary-foreground": "#18181b",
    muted: "#f4f4f5",
    "muted-foreground": "#6b6b74",
    accent: "#f4f4f5",
    "accent-foreground": "#18181b",
    border: "#e4e4e7",
    input: "#929294",
    ring: "#c8102e",
    highlight: "#c6f432",
    "highlight-foreground": "#0b0c0b",
    brand: "#c8102e",
    "brand-foreground": "#ffffff",
    destructive: "#dc2626",
    "destructive-foreground": "#ffffff",
    "destructive-soft": "#fbe5e5",
    "destructive-soft-foreground": "#a51d1d",
    warning: "#d97706",
    "warning-foreground": "#0b0c0b",
    "warning-soft": "#faefe1",
    "warning-soft-foreground": "#a35905",
    success: "#16a34a",
    "success-foreground": "#0b0c0b",
    "success-soft": "#e3f4e9",
    "success-soft-foreground": "#117a38",
    info: "#2563eb",
    "info-foreground": "#ffffff",
    "info-soft": "#e5ecfd",
    "info-soft-foreground": "#1c4ab0",
    "chart-1": "#00a35f",
    "chart-2": "#e11d48",
    "chart-3": "#1d6fff",
    "chart-4": "#c58300",
    "chart-5": "#9333ea",
    "chart-6": "#0891b2",
    "chart-7": "#db2777",
    "chart-8": "#57606a",
  },
  dark: {
    background: "#09090b",
    foreground: "#fafafa",
    card: "#09090b",
    "card-foreground": "#fafafa",
    popover: "#151517",
    "popover-foreground": "#fafafa",
    primary: "#ff6b7d",
    "primary-foreground": "#0b0c0b",
    secondary: "#1a1a1c",
    "secondary-foreground": "#fafafa",
    muted: "#1a1a1c",
    "muted-foreground": "#a1a1aa",
    accent: "#1a1a1c",
    "accent-foreground": "#fafafa",
    border: "#2a2a2e",
    input: "#636366",
    ring: "#ff6b7d",
    highlight: "#c6f432",
    "highlight-foreground": "#0b0c0b",
    brand: "#c8102e",
    "brand-foreground": "#ffffff",
    destructive: "#f87171",
    "destructive-foreground": "#0b0c0b",
    "destructive-soft": "#391e1f",
    "destructive-soft-foreground": "#fa9c9c",
    warning: "#fbbf24",
    "warning-foreground": "#0b0c0b",
    "warning-soft": "#392d10",
    "warning-soft-foreground": "#fcd266",
    success: "#4ade80",
    "success-foreground": "#0b0c0b",
    "success-soft": "#163422",
    "success-soft-foreground": "#80e8a6",
    info: "#60a5fa",
    "info-foreground": "#0b0c0b",
    "info-soft": "#1a283b",
    "info-soft-foreground": "#90c0fc",
    "chart-1": "#22d17f",
    "chart-2": "#ff4d6d",
    "chart-3": "#5b9bff",
    "chart-4": "#ffb020",
    "chart-5": "#b46bff",
    "chart-6": "#22c3e6",
    "chart-7": "#ff6fb5",
    "chart-8": "#9aa4ae",
  },
};

export type ContrastUse = "text" | "graphic";

export interface ContrastPair {
  readonly foreground: ColorToken;
  readonly background: ColorToken;
  readonly use: ContrastUse;
}

export const MINIMUM_CONTRAST: Readonly<Record<ContrastUse, number>> = { text: 4.5, graphic: 3 };

const STATUSES = ["destructive", "warning", "success", "info"] as const;
const CHARTS = ["chart-1", "chart-2", "chart-3", "chart-4", "chart-5", "chart-6", "chart-7", "chart-8"] as const;

const text = (foreground: ColorToken, background: ColorToken): ContrastPair => ({
  foreground,
  background,
  use: "text",
});
const graphic = (foreground: ColorToken, background: ColorToken): ContrastPair => ({
  foreground,
  background,
  use: "graphic",
});

/** Every pair of colors the web puts one over the other, checked in both themes. See ADR-0017. */
export const CONTRAST_PAIRS: readonly ContrastPair[] = [
  text("foreground", "background"),
  text("card-foreground", "card"),
  text("popover-foreground", "popover"),
  text("muted-foreground", "background"),
  text("muted-foreground", "muted"),
  text("muted-foreground", "popover"),
  text("primary", "background"),
  text("primary-foreground", "primary"),
  text("secondary-foreground", "secondary"),
  text("accent-foreground", "accent"),
  text("highlight-foreground", "highlight"),
  ...STATUSES.flatMap((status) => [
    text(`${status}-foreground`, status),
    text(`${status}-soft-foreground`, `${status}-soft`),
    graphic(status, "background"),
  ]),
  graphic("input", "background"),
  graphic("input", "popover"),
  graphic("ring", "background"),
  graphic("highlight", "background"),
  graphic("brand", "background"),
  graphic("brand-foreground", "brand"),
  ...CHARTS.map((chart) => graphic(chart, "background")),
];

export interface ContrastException {
  readonly theme: Theme;
  readonly foreground: ColorToken;
  readonly background: ColorToken;
  readonly decision: `ADR-${string}`;
}

/** The only pairs allowed below the WCAG AA minimum. See ADR-0017. */
export const CONTRAST_EXCEPTIONS: readonly ContrastException[] = [
  { theme: "light", foreground: "highlight", background: "background", decision: "ADR-0017" },
];

export const DENSITIES = ["default", "comfortable"] as const;
export type Density = (typeof DENSITIES)[number];

export const CONTROL_HEIGHT: Readonly<Record<Density, string>> = { default: "40px", comfortable: "48px" };

export const RADIUS = "0px";

export const CONTENT_MAX_WIDTH = "1440px";

export const TEXT_SIZES = {
  xs: "12px",
  sm: "13px",
  base: "14px",
  lg: "16px",
  xl: "20px",
  "2xl": "26px",
  "3xl": "40px",
} as const;

export const FONT_STACKS = {
  sans: "var(--font-geist-sans), system-ui, sans-serif",
  display: "var(--font-archivo), var(--font-archivo-latin-ext), system-ui, sans-serif",
  mono: "var(--font-jetbrains-mono), ui-monospace, monospace",
} as const;

export const ENTER_MOTION = { duration: "280ms", easing: "cubic-bezier(0.34, 1.56, 0.64, 1)" } as const;
