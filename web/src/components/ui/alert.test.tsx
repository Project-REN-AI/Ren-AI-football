// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Alert } from "./alert";

afterEach(cleanup);

describe("Alert", () => {
  it.each(["error", "warning"] as const)("announces a %s at once, with its title and body", (status) => {
    render(
      <Alert status={status} title="Partida indisponível">
        Tente de novo em instantes.
      </Alert>,
    );

    expect(screen.getByRole("alert").textContent).toBe("Partida indisponívelTente de novo em instantes.");
  });

  it.each(["success", "info"] as const)("announces a %s politely", (status) => {
    render(<Alert status={status} title="Relatório salvo" />);

    expect(screen.getByRole("status").textContent).toBe("Relatório salvo");
    expect(screen.queryByRole("alert")).toBeNull();
  });
});
