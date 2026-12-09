// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { StatusBadge } from "./badge";
import { STATUSES } from "./status";

afterEach(cleanup);

describe("StatusBadge", () => {
  it.each(STATUSES)("shows the %s icon next to the written label", (status) => {
    render(<StatusBadge status={status}>Ao vivo</StatusBadge>);

    const badge = screen.getByText("Ao vivo");
    expect(badge.querySelector("svg[aria-hidden='true']")).not.toBeNull();
  });

  it("gives each status its own icon", () => {
    const icons = STATUSES.map((status) => {
      const { container, unmount } = render(<StatusBadge status={status}>Estado</StatusBadge>);
      const icon = container.querySelector("svg")?.getAttribute("class") ?? "";
      unmount();
      return icon;
    });

    expect(new Set(icons).size).toBe(STATUSES.length);
  });
});
