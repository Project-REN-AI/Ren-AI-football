// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Timeline } from "./timeline";

afterEach(cleanup);

describe("Timeline", () => {
  it("lists its events in the order given, named by its label, each with its title and when", () => {
    render(
      <Timeline
        label="Nomes anteriores"
        events={[
          { key: "b", title: "Arsenal FC", when: "de 2025 até 2026" },
          { key: "a", title: "Woolwich Arsenal", when: "de 2024 até 2025" },
        ]}
      />,
    );

    const events = within(screen.getByRole("list", { name: "Nomes anteriores" })).getAllByRole("listitem");
    expect(events.map((event) => event.textContent)).toEqual([
      "Arsenal FCde 2025 até 2026",
      "Woolwich Arsenalde 2024 até 2025",
    ]);
  });
});
