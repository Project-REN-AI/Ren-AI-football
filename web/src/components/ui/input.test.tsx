// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Input } from "./input";
import { Label } from "./label";

afterEach(cleanup);

describe("Input with Label", () => {
  it("is a text field named by its label that keeps what is typed", () => {
    render(
      <>
        <Label htmlFor="player">Jogador</Label>
        <Input id="player" />
      </>,
    );
    const field = screen.getByRole("textbox", { name: "Jogador" });

    fireEvent.change(field, { target: { value: "Marta" } });

    expect(screen.getByRole("textbox", { name: "Jogador" })).toHaveProperty("value", "Marta");
  });

  it("reports itself invalid when aria-invalid is set", () => {
    render(<Input aria-label="Minuto" aria-invalid />);

    expect(screen.getByRole("textbox", { name: "Minuto" }).getAttribute("aria-invalid")).toBe("true");
  });
});
