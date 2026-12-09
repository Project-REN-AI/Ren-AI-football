// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { isSearchShortcut, Topbar } from "./topbar";

afterEach(cleanup);

describe("isSearchShortcut", () => {
  it.each([
    [{ key: "k", metaKey: true, ctrlKey: false }, true],
    [{ key: "K", metaKey: false, ctrlKey: true }, true],
    [{ key: "k", metaKey: false, ctrlKey: false }, false],
    [{ key: "j", metaKey: true, ctrlKey: false }, false],
  ])("%j is the shortcut: %s", (event, shortcut) => {
    expect(isSearchShortcut(event)).toBe(shortcut);
  });
});

describe("Topbar", () => {
  it.each([{ metaKey: true }, { ctrlKey: true }])("focuses the search field on K with %j", (modifier) => {
    render(<Topbar menuOpen={false} onToggleMenu={() => undefined} />);

    fireEvent.keyDown(document, { key: "k", ...modifier });

    expect(document.activeElement).toBe(screen.getByRole("searchbox", { name: "Buscar" }));
  });

  it("leaves the focus alone on other keys", () => {
    render(<Topbar menuOpen={false} onToggleMenu={() => undefined} />);

    fireEvent.keyDown(document, { key: "k" });

    expect(document.activeElement).not.toBe(screen.getByRole("searchbox", { name: "Buscar" }));
  });

  it("offers notifications and the account as buttons", () => {
    render(<Topbar menuOpen={false} onToggleMenu={() => undefined} />);

    expect(screen.getByRole("button", { name: "Notificações" })).not.toBeNull();
    expect(screen.getByRole("button", { name: "Conta" })).not.toBeNull();
  });
});
