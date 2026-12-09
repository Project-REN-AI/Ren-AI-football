// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Breadcrumb } from "./breadcrumb";

afterEach(cleanup);

describe("Breadcrumb", () => {
  it("links each crumb of the trail and marks the current page without a link", () => {
    render(
      <Breadcrumb
        trail={[
          { label: "Competições", href: "/competitions" },
          { label: "Premier League", href: "/competitions/1" },
        ]}
        current="2025/26"
      />,
    );

    const trail = screen.getByRole("navigation", { name: "Trilha" });
    expect(
      within(trail)
        .getAllByRole("link")
        .map((link) => [link.textContent, link.getAttribute("href")]),
    ).toEqual([
      ["Competições", "/competitions"],
      ["Premier League", "/competitions/1"],
    ]);
    expect(within(trail).getByText("2025/26").getAttribute("aria-current")).toBe("page");
  });
});
