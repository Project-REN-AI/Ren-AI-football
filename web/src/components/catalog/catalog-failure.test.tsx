// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import type { ProblemCode } from "../../domain/problem";
import { CatalogFailureAlert } from "./catalog-failure";

afterEach(cleanup);

describe("CatalogFailureAlert", () => {
  it("offers the trace id to copy for the support", () => {
    render(
      <CatalogFailureAlert
        failure={{ code: "catalog.match-not-found" as ProblemCode, traceId: "4bf92f3577b34da6a3ce929d0e0e4736" }}
      />,
    );

    expect(screen.getByRole("alert").textContent).toContain("Não encontramos essa Partida.");
    expect(screen.getByText("Detalhes para o suporte")).toBeDefined();
    expect(screen.getByRole("button", { name: "Copiar identificador" })).toBeDefined();
  });

  it("has no details for the support when the catalog did not answer", () => {
    render(<CatalogFailureAlert failure={{ code: "common.dependency-unavailable" as ProblemCode }} />);

    expect(screen.getByRole("alert").textContent).toBe(
      "Um serviço de que dependemos está fora do ar. Tente novamente em instantes.",
    );
    expect(screen.queryByText("Detalhes para o suporte")).toBeNull();
  });
});
