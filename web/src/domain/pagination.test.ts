// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { pageCount, pageNumber, pageRequest, pageWindow } from "./pagination";

describe("pageNumber", () => {
  it.each([
    [undefined, 1],
    ["1", 1],
    ["3", 3],
    ["0", 1],
    ["-2", 1],
    ["2.5", 1],
    ["abc", 1],
    [["4", "5"], 4],
  ])("reads the page %j as %i", (value, page) => {
    expect(pageNumber(value)).toBe(page);
  });
});

describe("pageRequest", () => {
  it("skips the pages before the one asked for", () => {
    expect(pageRequest(3, 50)).toEqual({ offset: 100, limit: 50 });
  });
});

describe("pageWindow", () => {
  it.each([
    [1, 1, [1]],
    [1, 3, [1, 2, 3]],
    [1, 8, [1, 2, "gap", 8]],
    [5, 8, [1, "gap", 4, 5, 6, "gap", 8]],
    [3, 8, [1, 2, 3, 4, "gap", 8]],
    [8, 8, [1, "gap", 7, 8]],
  ])("numbers the pages around page %i of %i", (page, pages, window) => {
    expect(pageWindow(page, pages)).toEqual(window);
  });
});

describe("pageCount", () => {
  it.each([
    [0, 1],
    [50, 1],
    [51, 2],
    [380, 8],
  ])("counts %i items as %i pages of 50", (total, pages) => {
    expect(pageCount(total, 50)).toBe(pages);
  });
});
