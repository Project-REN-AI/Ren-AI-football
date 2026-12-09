// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Sidebar } from "./sidebar";

afterEach(cleanup);

function renderSidebar(pathname: string | null) {
  let navigations = 0;
  render(<Sidebar pathname={pathname} open={false} onNavigate={() => (navigations += 1)} />);
  return () => navigations;
}

describe("Sidebar", () => {
  it("lists the main navigation and marks the current page", () => {
    renderSidebar("/");

    const navigation = screen.getByRole("navigation", { name: "Principal" });
    expect(within(navigation).getByRole("link", { name: "Início" }).getAttribute("aria-current")).toBe("page");
  });

  it("leads to the Competitions of the catalog, current on any page under them", () => {
    renderSidebar("/competitions/5b0b2f1e-4c3a-4d8e-9f10-2a3b4c5d6e7f");

    const navigation = screen.getByRole("navigation", { name: "Principal" });
    const competitions = within(navigation).getByRole("link", { name: "Competições" });
    expect([competitions.getAttribute("href"), competitions.getAttribute("aria-current")]).toEqual([
      "/competitions",
      "page",
    ]);
  });

  it("marks no page as current when the path matches none", () => {
    renderSidebar("/inexistente");

    const navigation = screen.getByRole("navigation", { name: "Principal" });
    expect(within(navigation).getByRole("link", { name: "Início" }).getAttribute("aria-current")).toBeNull();
  });

  it("links the lockup to the home page", () => {
    renderSidebar(null);

    expect(screen.getByRole("link", { name: "Ren Football" }).getAttribute("href")).toBe("/");
  });

  it("reports every followed link, so the narrow-screen menu can close", () => {
    const navigations = renderSidebar("/");

    fireEvent.click(screen.getByRole("link", { name: "Ren Football" }));
    fireEvent.click(screen.getByRole("link", { name: "Início" }));

    expect(navigations()).toBe(2);
  });
});
