// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import HomePage from "./page";

afterEach(cleanup);

describe("HomePage", () => {
  it("names the product in the main heading", () => {
    render(<HomePage />);

    expect(screen.queryByRole("heading", { level: 1, name: "Ren Football" })).not.toBeNull();
  });

  it("announces the scoreboard by its accessible name", () => {
    render(<HomePage />);

    expect(screen.getByRole("status", { name: "Placar" }).textContent).toBe("0 x 0");
  });
});
