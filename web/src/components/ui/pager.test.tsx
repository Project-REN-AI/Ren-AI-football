// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Pager } from "./pager";

afterEach(cleanup);

const href = (page: number) => `/seasons/1?page=${page}`;

function links(): [string | null, string | null][] {
  const pagination = screen.getByRole("navigation", { name: "Paginação" });
  return within(pagination)
    .getAllByRole("link")
    .map((link) => [link.getAttribute("aria-label") ?? link.textContent, link.getAttribute("href")]);
}

describe("Pager", () => {
  it("numbers the pages and links only to the next one from the first", () => {
    render(<Pager page={1} pages={3} href={href} />);

    expect(links()).toEqual([
      ["Página 2", "/seasons/1?page=2"],
      ["Página 3", "/seasons/1?page=3"],
      ["Próxima", "/seasons/1?page=2"],
    ]);
    expect(screen.getByText("1").getAttribute("aria-current")).toBe("page");
  });

  it("links only to the previous page from the last", () => {
    render(<Pager page={3} pages={3} href={href} />);

    expect(links().map(([name]) => name)).toEqual(["Anterior", "Página 1", "Página 2"]);
  });

  it("marks the pages it leaves out", () => {
    render(<Pager page={5} pages={8} href={href} />);

    const pagination = screen.getByRole("navigation", { name: "Paginação" });
    expect(
      within(pagination)
        .getAllByRole("listitem")
        .map((item) => item.textContent),
    ).toEqual(["1", "…", "4", "5", "6", "…", "8"]);
  });

  it("shows nothing when the listing fits in one page", () => {
    render(<Pager page={1} pages={1} href={href} />);

    expect(screen.queryByRole("navigation")).toBeNull();
  });
});
