// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Tooltip, TooltipContent, TooltipProvider, TooltipTrigger } from "./tooltip";

afterEach(cleanup);

describe("Tooltip", () => {
  it("describes its trigger once the trigger gets keyboard focus", () => {
    render(
      <TooltipProvider>
        <Tooltip>
          <TooltipTrigger>xG</TooltipTrigger>
          <TooltipContent>Chance de gol do chute</TooltipContent>
        </Tooltip>
      </TooltipProvider>,
    );

    fireEvent.focus(screen.getByRole("button", { name: "xG" }));

    expect(screen.getByRole("tooltip").textContent).toBe("Chance de gol do chute");
  });
});
