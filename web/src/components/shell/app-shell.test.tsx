// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { AppShell } from "./app-shell";

afterEach(cleanup);

describe("AppShell", () => {
  it("puts the page in the main landmark, next to the navigation", () => {
    render(
      <AppShell>
        <h1>Partidas</h1>
      </AppShell>,
    );

    expect(screen.getByRole("main").textContent).toBe("Partidas");
    expect(screen.getByRole("navigation", { name: "Principal" })).not.toBeNull();
  });

  it("credits the sources of the data in the footer, StatsBomb also by its logo", () => {
    render(
      <AppShell>
        <h1>Partidas</h1>
      </AppShell>,
    );

    const footer = screen.getByRole("contentinfo");
    expect(footer.textContent).toContain("Dados de eventos: StatsBomb Open Data");
    expect(footer.textContent).toContain("Football data provided by the Football-Data.org API");
    expect(within(footer).getByRole("img", { name: "StatsBomb" })).toBeDefined();
  });

  it("opens the menu from its button and closes it when a link is followed", () => {
    render(
      <AppShell>
        <h1>Partidas</h1>
      </AppShell>,
    );
    const menu = screen.getByRole("button", { name: "Menu" });

    fireEvent.click(menu);
    const opened = menu.getAttribute("aria-expanded");
    fireEvent.click(screen.getByRole("link", { name: "Início" }));

    expect([opened, menu.getAttribute("aria-expanded")]).toEqual(["true", "false"]);
  });

  it.each([
    ["Escape", () => fireEvent.keyDown(document, { key: "Escape" })],
    ["the backdrop", () => fireEvent.click(screen.getByRole("button", { name: "Fechar menu" }))],
  ])("closes the open menu on %s", (_, close) => {
    render(
      <AppShell>
        <h1>Partidas</h1>
      </AppShell>,
    );
    const menu = screen.getByRole("button", { name: "Menu" });
    fireEvent.click(menu);

    close();

    expect(menu.getAttribute("aria-expanded")).toBe("false");
    expect(screen.queryByRole("button", { name: "Fechar menu" })).toBeNull();
  });

  it("ignores other keys while the menu is open", () => {
    render(
      <AppShell>
        <h1>Partidas</h1>
      </AppShell>,
    );
    const menu = screen.getByRole("button", { name: "Menu" });
    fireEvent.click(menu);

    fireEvent.keyDown(document, { key: "Enter" });

    expect(menu.getAttribute("aria-expanded")).toBe("true");
  });
});
