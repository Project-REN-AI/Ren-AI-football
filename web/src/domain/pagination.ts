// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

const WHOLE_NUMBER = /^\d+$/;

/** The page a search parameter asks for, counted from 1; anything but a positive integer asks for the first. */
export function pageNumber(value: string | readonly string[] | undefined): number {
  const raw = typeof value === "string" ? value : value?.[0];
  if (raw === undefined || !WHOLE_NUMBER.test(raw)) return 1;
  return Math.max(1, Number(raw));
}

/** The offset and limit that read page `page` of `size` items. */
export function pageRequest(page: number, size: number): { readonly offset: number; readonly limit: number } {
  return { offset: (page - 1) * size, limit: size };
}

/** How many pages of `size` items hold `total` items; an empty listing still has one page. */
export function pageCount(total: number, size: number): number {
  return Math.max(1, Math.ceil(total / size));
}
