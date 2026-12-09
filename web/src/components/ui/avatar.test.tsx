// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Avatar, initialsOf } from "./avatar";

afterEach(cleanup);

describe("initialsOf", () => {
  it.each([
    ["Marta Vieira da Silva", "MS"],
    ["  ana   maria ", "AM"],
    ["Pelé", "P"],
    ["", ""],
  ])("turns %j into %j", (name, initials) => {
    expect(initialsOf(name)).toBe(initials);
  });
});

describe("Avatar", () => {
  it("names the button around it only through the button's own label, showing the initials meanwhile", () => {
    render(
      <button type="button" aria-label="Conta de Marta Vieira da Silva">
        <Avatar name="Marta Vieira da Silva" />
      </button>,
    );

    const button = screen.getByRole("button", { name: "Conta de Marta Vieira da Silva" });
    expect(button.textContent).toBe("MS");
    expect(screen.queryByRole("img")).toBeNull();
  });
});
