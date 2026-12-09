// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Skeleton } from "./skeleton";

afterEach(cleanup);

describe("Skeleton", () => {
  it("is hidden from assistive technology", () => {
    const { container } = render(<Skeleton className="h-4 w-32" />);

    expect(container.firstElementChild?.getAttribute("aria-hidden")).toBe("true");
  });
});
