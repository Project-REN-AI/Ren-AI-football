// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { catalogExample } from "../../../testing/catalog-contract";
import { useCatalogServer } from "../../../testing/catalog-page-server";
import PlayerPage from "./page";

const server = useCatalogServer();
const ID = "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d";

function notFoundProblem(code: string): Record<string, unknown> {
  return {
    ...catalogExample("getTeam", "notFound", 404),
    type: `https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/${code}.md`,
    code,
  };
}

async function show(): Promise<void> {
  render(await PlayerPage({ params: Promise.resolve({ id: ID }) }));
}

function details(): (string | null)[] {
  return screen.getAllByRole("definition").map((definition) => definition.textContent);
}

describe("PlayerPage", () => {
  it("shows the name of the Player, its date of birth and its nationality", async () => {
    server().answer(`/players/${ID}`, { status: 200, body: catalogExample("getPlayer", "complete") });

    await show();

    expect(screen.getByRole("heading", { level: 1, name: "Bukayo Saka" })).toBeDefined();
    expect(screen.getAllByRole("term").map((term) => term.textContent)).toEqual(["Nascimento", "Nacionalidade"]);
    expect(details()).toEqual(["05/09/2001", "England"]);
  });

  it("says the Data Provider does not give the date of birth nor the nationality", async () => {
    server().answer(`/players/${ID}`, { status: 200, body: { ...catalogExample("getPlayer", "nameOnly"), id: ID } });

    await show();

    expect(screen.getByRole("heading", { level: 1, name: "Declan Rice" })).toBeDefined();
    expect(details()).toEqual(["Não informado", "Não informada"]);
  });

  it("says in Portuguese that the Player was not found, with the trace id for the support", async () => {
    server().answer(`/players/${ID}`, { status: 404, body: notFoundProblem("catalog.player-not-found") });

    await show();

    expect(screen.getByRole("heading", { level: 1, name: "Jogador" })).toBeDefined();
    const alert = within(screen.getByRole("alert"));
    expect(alert.getByText("Não encontramos esse Jogador.")).toBeDefined();
    expect(alert.getByText("4bf92f3577b34da6a3ce929d0e0e4736")).toBeDefined();
  });

  it("says in Portuguese that the catalog is down", async () => {
    server().answer(`/players/${ID}`, { status: 503, body: "down", contentType: "text/plain" });

    await show();

    expect(
      within(screen.getByRole("alert")).getByText(
        "Um serviço de que dependemos está fora do ar. Tente novamente em instantes.",
      ),
    ).toBeDefined();
  });
});
