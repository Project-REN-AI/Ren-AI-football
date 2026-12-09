// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Lockup } from "./logo";

afterEach(cleanup);

describe("Lockup", () => {
  it("is named by the product name alone, with the mark hidden from assistive technology", () => {
    render(
      <h2>
        <Lockup />
      </h2>,
    );

    expect(screen.queryByRole("heading", { name: "Ren Football" })).not.toBeNull();
    expect(screen.queryByRole("img")).toBeNull();
  });
});
