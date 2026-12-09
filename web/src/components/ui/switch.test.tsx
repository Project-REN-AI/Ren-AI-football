// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Switch } from "./switch";

afterEach(cleanup);

describe("Switch", () => {
  it("is a switch that turns on and off when clicked", () => {
    render(<Switch aria-label="Notificações" />);
    const toggle = screen.getByRole("switch", { name: "Notificações" });

    fireEvent.click(toggle);
    const afterOne = toggle.getAttribute("aria-checked");
    fireEvent.click(toggle);

    expect([afterOne, toggle.getAttribute("aria-checked")]).toEqual(["true", "false"]);
  });
});
