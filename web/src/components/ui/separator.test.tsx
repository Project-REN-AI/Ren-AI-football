// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Separator } from "./separator";

afterEach(cleanup);

describe("Separator", () => {
  it("is not announced while decorative", () => {
    render(<Separator />);

    expect(screen.queryByRole("separator")).toBeNull();
  });

  it("is a vertical separator when it is not decorative", () => {
    render(<Separator decorative={false} orientation="vertical" />);

    expect(screen.getByRole("separator").getAttribute("aria-orientation")).toBe("vertical");
  });
});
