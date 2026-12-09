// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

const WHOLE_NUMBER = /^\d+$/;

/** The page a search parameter asks for, counted from 1; anything but a positive integer asks for the first. */
export function pageNumber(value: string | readonly string[] | undefined): number {
  const raw = typeof value === "string" ? value : value?.[0];
  if (raw === undefined || !WHOLE_NUMBER.test(raw)) return 1;
  return Math.max(1, Number(raw));
}

/** Which slice of a listing to read: skip `offset` items, then read at most `limit`. */
export interface PageRequest {
  readonly offset: number;
  readonly limit: number;
}

/** The PageRequest that reads page `page` of `size` items. */
export function pageRequest(page: number, size: number): PageRequest {
  return { offset: (page - 1) * size, limit: size };
}

/** How many pages of `size` items hold `total` items; an empty listing still has one page. */
export function pageCount(total: number, size: number): number {
  return Math.max(1, Math.ceil(total / size));
}

/**
 * The page numbers to offer from page `page` of `pages`: the first, the last and the ones next to the current, with a
 * `gap` where numbers are left out.
 */
export function pageWindow(page: number, pages: number): (number | "gap")[] {
  const shown = Array.from({ length: pages }, (_, index) => index + 1).filter(
    (candidate) => candidate === 1 || candidate === pages || Math.abs(candidate - page) <= 1,
  );
  return shown.flatMap((candidate, index) => {
    const previous = shown[index - 1];
    return previous !== undefined && candidate - previous > 1 ? ["gap" as const, candidate] : [candidate];
  });
}
