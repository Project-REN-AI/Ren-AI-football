// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import Link from "next/link";
import { afterEach, describe, expect, it } from "vitest";
import { Button, DestructiveButton } from "./button";

afterEach(cleanup);

describe("Button", () => {
  it("is a button named by its label that reports clicks", () => {
    let clicks = 0;
    render(<Button onClick={() => (clicks += 1)}>Salvar</Button>);

    fireEvent.click(screen.getByRole("button", { name: "Salvar" }));

    expect(clicks).toBe(1);
  });

  it("renders its child instead of a button when asChild is set", () => {
    render(
      <Button asChild variant="link">
        <Link href="/partidas">Partidas</Link>
      </Button>,
    );

    expect(screen.getByRole("link", { name: "Partidas" }).getAttribute("href")).toBe("/partidas");
    expect(screen.queryByRole("button")).toBeNull();
  });

  it("does not report clicks while disabled", () => {
    let clicks = 0;
    render(
      <Button disabled onClick={() => (clicks += 1)}>
        Salvar
      </Button>,
    );

    fireEvent.click(screen.getByRole("button", { name: "Salvar" }));

    expect(clicks).toBe(0);
  });
});

describe("DestructiveButton", () => {
  it("is named by its written label alone, with the trash icon hidden", () => {
    render(<DestructiveButton>Excluir relatório</DestructiveButton>);

    const button = screen.getByRole("button", { name: "Excluir relatório" });
    expect(button.querySelector("svg")?.getAttribute("aria-hidden")).toBe("true");
  });
});
