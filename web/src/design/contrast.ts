// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

export type HexColor = `#${string}`;

const HEX = /^#[0-9a-f]{6}$/i;

function channels(color: HexColor): readonly [number, number, number] {
  if (!HEX.test(color)) throw new Error(`not a #rrggbb color: ${color}`);
  const value = Number.parseInt(color.slice(1), 16);
  return [(value >> 16) & 0xff, (value >> 8) & 0xff, value & 0xff];
}

function linear(channel: number): number {
  const srgb = channel / 255;
  return srgb <= 0.03928 ? srgb / 12.92 : ((srgb + 0.055) / 1.055) ** 2.4;
}

function relativeLuminance(color: HexColor): number {
  const [red, green, blue] = channels(color);
  return 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue);
}

/**
 * WCAG 2.x contrast ratio between two `#rrggbb` colors, from 1 (same luminance) to 21 (black on white).
 * Throws on any other color syntax.
 */
export function contrastRatio(first: HexColor, second: HexColor): number {
  const a = relativeLuminance(first);
  const b = relativeLuminance(second);
  return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
}
