// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen } from "@testing-library/react";
import Link from "next/link";
import { afterEach, describe, expect, it } from "vitest";
import { EmptyState } from "./empty-state";

afterEach(cleanup);

describe("EmptyState", () => {
  it("says what is missing in words, the drawing hidden from assistive technology", () => {
    render(<EmptyState>Nenhuma Partida nesta Temporada.</EmptyState>);

    const empty = screen.getByRole("status");
    expect(empty.textContent).toBe("Nenhuma Partida nesta Temporada.");
    expect(empty.querySelector("svg")?.getAttribute("aria-hidden")).toBe("true");
  });

  it("offers its action", () => {
    render(<EmptyState action={<Link href="/competitions">Ver Competições</Link>}>Nada aqui.</EmptyState>);

    expect(screen.getByRole("link", { name: "Ver Competições" }).getAttribute("href")).toBe("/competitions");
  });
});
