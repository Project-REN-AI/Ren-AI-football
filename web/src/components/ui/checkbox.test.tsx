// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Checkbox } from "./checkbox";
import { Label } from "./label";

afterEach(cleanup);

describe("Checkbox", () => {
  it("is a checkbox named by its label that toggles when clicked", () => {
    render(
      <>
        <Checkbox id="live" />
        <Label htmlFor="live">Só ao vivo</Label>
      </>,
    );
    const checkbox = screen.getByRole("checkbox", { name: "Só ao vivo" });

    fireEvent.click(checkbox);

    expect(checkbox.getAttribute("aria-checked")).toBe("true");
  });
});
