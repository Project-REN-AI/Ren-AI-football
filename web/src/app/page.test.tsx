// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import HomePage from "./page";

afterEach(cleanup);

describe("HomePage", () => {
  it("names the product in the main heading", () => {
    render(<HomePage />);

    expect(screen.getByRole("heading", { level: 1, name: "Scout" })).toBeDefined();
  });

  it("shows the scoreboard inside the main landmark", () => {
    render(<HomePage />);

    expect(within(screen.getByRole("main")).getByText("0 x 0")).toBeDefined();
  });
});
