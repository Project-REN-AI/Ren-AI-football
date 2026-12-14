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

const SQUADS = `/players/${ID}/squads?offset=0&limit=50`;
const EMPTY_SQUADS = { items: [], offset: 0, limit: 50, total: 0 };

async function show(searchParams: Record<string, string> = {}): Promise<void> {
  render(await PlayerPage({ params: Promise.resolve({ id: ID }), searchParams: Promise.resolve(searchParams) }));
}

function answerPlayer(squads: unknown = catalogExample("listPlayerSquads", "squads")): void {
  server().answer(`/players/${ID}`, { status: 200, body: catalogExample("getPlayer", "complete") });
  server().answer(SQUADS, { status: 200, body: squads });
}

function squadsSection(): ReturnType<typeof within> {
  return within(screen.getByRole("region", { name: "Elencos" }));
}

function details(): (string | null)[] {
  return screen.getAllByRole("definition").map((definition) => definition.textContent);
}

describe("PlayerPage", () => {
  it("shows the name of the Player, its date of birth and its nationality", async () => {
    answerPlayer();

    await show();

    expect(screen.getByRole("heading", { level: 1, name: "Bukayo Saka" })).toBeDefined();
    expect(screen.getAllByRole("term").map((term) => term.textContent)).toEqual(["Nascimento", "Nacionalidade"]);
    expect(details()).toEqual(["05/09/2001", "England"]);
  });

  it("says the Data Provider does not give the date of birth nor the nationality", async () => {
    server().answer(`/players/${ID}`, { status: 200, body: { ...catalogExample("getPlayer", "nameOnly"), id: ID } });
    server().answer(SQUADS, { status: 200, body: EMPTY_SQUADS });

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

  it("lists the Squads of the Player with links to the Season and to the Team in that Season", async () => {
    answerPlayer();

    await show();

    const table = within(squadsSection().getByRole("table", { name: "Elencos" }));
    const rows = table.getAllByRole("row").slice(1);
    expect(
      rows.map((row) =>
        within(row)
          .getAllByRole("cell")
          .map((cell) => cell.textContent),
      ),
    ).toEqual([
      ["2025/26", "Arsenal FC", "7", "Right Wing"],
      ["2024/25", "Arsenal FC", "—", "—"],
    ]);
    expect(table.getAllByRole("link", { name: "Arsenal FC" }).map((link) => link.getAttribute("href"))).toEqual([
      "/teams/3c4d5e6f-7081-4293-a4b5-c6d7e8f90a1b?season=7d4e5f60-7182-4a93-b4c5-d6e7f8091a2b",
      "/teams/3c4d5e6f-7081-4293-a4b5-c6d7e8f90a1b?season=3e2d1c0b-9a8f-4e7d-a6c5-b4a392817f6e",
    ]);
    expect(table.getByRole("link", { name: "2025/26" }).getAttribute("href")).toBe(
      "/seasons/7d4e5f60-7182-4a93-b4c5-d6e7f8091a2b",
    );
  });

  it("says the Player is in no Squad", async () => {
    answerPlayer(EMPTY_SQUADS);

    await show();

    expect(squadsSection().getByRole("status").textContent).toBe("Nenhum Elenco deste Jogador.");
    expect(screen.queryByRole("table", { name: "Elencos" })).toBeNull();
  });

  it("pages the Squads of the Player", async () => {
    server().answer(`/players/${ID}`, { status: 200, body: catalogExample("getPlayer", "complete") });
    server().answer(`/players/${ID}/squads?offset=50&limit=50`, {
      status: 200,
      body: { ...catalogExample("listPlayerSquads", "squads"), offset: 50, total: 52 },
    });

    await show({ page: "2" });

    expect(
      within(screen.getByRole("navigation", { name: "Paginação" }))
        .getByRole("link", { name: "Anterior" })
        .getAttribute("href"),
    ).toBe(`/players/${ID}?page=1`);
  });

  it("says in Portuguese that the Squads could not be read, keeping the Player", async () => {
    server().answer(`/players/${ID}`, { status: 200, body: catalogExample("getPlayer", "complete") });
    server().answer(SQUADS, { status: 503, body: "down", contentType: "text/plain" });

    await show();

    expect(screen.getByRole("heading", { level: 1, name: "Bukayo Saka" })).toBeDefined();
    expect(
      within(squadsSection().getByRole("alert")).getByText(
        "Um serviço de que dependemos está fora do ar. Tente novamente em instantes.",
      ),
    ).toBeDefined();
  });
});
