// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Pager } from "./pager";

afterEach(cleanup);

const href = (page: number) => `/seasons/1?page=${page}`;

describe("Pager", () => {
  it("links only to the next page from the first", () => {
    render(<Pager page={1} pages={3} href={href} />);

    const pagination = screen.getByRole("navigation", { name: "Paginação" });
    expect(
      within(pagination)
        .getAllByRole("link")
        .map((link) => [link.textContent, link.getAttribute("href")]),
    ).toEqual([["Próxima", "/seasons/1?page=2"]]);
    expect(pagination.textContent).toContain("Página 1 de 3");
  });

  it("links only to the previous page from the last", () => {
    render(<Pager page={3} pages={3} href={href} />);

    const links = within(screen.getByRole("navigation", { name: "Paginação" })).getAllByRole("link");
    expect(links.map((link) => link.textContent)).toEqual(["Anterior"]);
  });

  it("shows nothing when the listing fits in one page", () => {
    render(<Pager page={1} pages={1} href={href} />);

    expect(screen.queryByRole("navigation")).toBeNull();
  });
});
