// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { catalogExample } from "../../../testing/catalog-contract";
import { useCatalogServer } from "../../../testing/catalog-page-server";
import SeasonPage from "./page";

const server = useCatalogServer();
const ID = "7d4e5f60-7182-4a93-b4c5-d6e7f8091a2b";
const COMPETITION_ID = "5b0b2f1e-4c3a-4d8e-9f10-2a3b4c5d6e7f";

async function show(searchParams: Record<string, string> = {}): Promise<void> {
  render(await SeasonPage({ params: Promise.resolve({ id: ID }), searchParams: Promise.resolve(searchParams) }));
}

const ARSENAL_ID = "3c4d5e6f-7081-4293-a4b5-c6d7e8f90a1b";
const TEAMS = `/seasons/${ID}/teams?offset=0&limit=200`;

function answerSeason(
  name: "updated" | "neverUpdated",
  matches: "threeMatches" | "empty",
  teams: "twoTeams" | "empty" = "twoTeams",
): void {
  server().answer(`/seasons/${ID}`, { status: 200, body: { ...catalogExample("getSeason", name), id: ID } });
  server().answer(`/competitions/${COMPETITION_ID}`, {
    status: 200,
    body: catalogExample("getCompetition", "premierLeague"),
  });
  server().answer(`/seasons/${ID}/matches?offset=0&limit=50`, {
    status: 200,
    body: catalogExample("listSeasonMatches", matches),
  });
  server().answer(TEAMS, { status: 200, body: catalogExample("listSeasonTeams", teams) });
}

function section(name: string): ReturnType<typeof within> {
  return within(screen.getByRole("region", { name }));
}

describe("SeasonPage", () => {
  it("lists the Matches by date in Brasília time, with their Teams, state and result", async () => {
    answerSeason("updated", "threeMatches");

    await show();

    expect(screen.getByRole("heading", { level: 1, name: "Premier League 2025/26" })).toBeDefined();
    const rows = within(screen.getByRole("table", { name: "Partidas" })).getAllByRole("row");
    expect(rows.map((row) => row.textContent)).toEqual([
      "Data e horaMandanteVisitanteEstadoResultado",
      "15/08/2025 16:00Arsenal FCChelsea FCEncerrada4 x 2",
      "16/08/2025 08:30Arsenal FCChelsea FCAdiada—",
      "24/05/2026 12:00Arsenal FCChelsea FCAgendada—",
    ]);
    expect(screen.getByRole("link", { name: "15/08/2025 16:00" }).getAttribute("href")).toBe(
      "/matches/9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d",
    );
  });

  it("links each Team of a Match to the Team", async () => {
    answerSeason("updated", "threeMatches");

    await show();

    const [home] = within(screen.getByRole("table", { name: "Partidas" })).getAllByRole("link", { name: "Arsenal FC" });
    expect(home?.getAttribute("href")).toBe(`/teams/${ARSENAL_ID}`);
  });

  it("lists the Teams of the Season by their current name, each a link to the Team", async () => {
    answerSeason("updated", "threeMatches");

    await show();

    const teams = within(screen.getByRole("table", { name: "Times" }));
    expect(teams.getAllByRole("row").map((row) => row.textContent)).toEqual(["Time", "Arsenal", "Chelsea FC"]);
    expect(teams.getByRole("link", { name: "Arsenal" }).getAttribute("href")).toBe(`/teams/${ARSENAL_ID}`);
  });

  it("says in words that the Season has no Team", async () => {
    answerSeason("updated", "empty", "empty");

    await show();

    expect(section("Times").getByRole("status").textContent).toBe("Nenhum Time nesta Temporada.");
  });

  it("says how many Teams it leaves out when the Season has more than it lists", async () => {
    answerSeason("updated", "threeMatches");
    server().answer(TEAMS, { status: 200, body: { ...catalogExample("listSeasonTeams", "twoTeams"), total: 202 } });

    await show();

    expect(screen.getByText("Mostrando 2 de 202 Times.")).toBeDefined();
  });

  it("still lists the Matches when its Teams cannot be read", async () => {
    answerSeason("updated", "threeMatches");
    server().answer(TEAMS, { status: 503, body: "down", contentType: "text/plain" });

    await show();

    expect(within(screen.getByRole("table", { name: "Partidas" })).getAllByRole("row")).toHaveLength(4);
    expect(section("Times").getByRole("alert").textContent).toBe(
      "Um serviço de que dependemos está fora do ar. Tente novamente em instantes.",
    );
  });

  it("says when the Season was last updated, in Brasília time", async () => {
    answerSeason("updated", "threeMatches");

    await show();

    expect(screen.getByText("Atualizado em 09/12/2026 00:12")).toBeDefined();
  });

  it("says the Season was never updated while no Catalog Sync has run", async () => {
    answerSeason("neverUpdated", "threeMatches");

    await show();

    expect(screen.getByText("Ainda sem atualização")).toBeDefined();
  });

  it("leads back to its Competition through the trail", async () => {
    answerSeason("updated", "threeMatches");

    await show();

    const trail = screen.getByRole("navigation", { name: "Trilha" });
    expect(within(trail).getByRole("link", { name: "Premier League" }).getAttribute("href")).toBe(
      `/competitions/${COMPETITION_ID}`,
    );
  });

  it("says in words that the Season has no Match", async () => {
    answerSeason("updated", "empty");

    await show();

    expect(section("Partidas").getByRole("status").textContent).toBe("Nenhuma Partida nesta Temporada.");
  });

  it("pages through the Matches", async () => {
    answerSeason("updated", "threeMatches");
    server().answer(`/seasons/${ID}/matches?offset=50&limit=50`, {
      status: 200,
      body: { ...catalogExample("listSeasonMatches", "threeMatches"), offset: 50, total: 380 },
    });

    await show({ page: "2" });

    const pagination = screen.getByRole("navigation", { name: "Paginação" });
    expect(within(pagination).getByRole("link", { name: "Página 8" }).getAttribute("href")).toBe(
      `/seasons/${ID}?page=8`,
    );
    expect(within(pagination).getByRole("link", { name: "Próxima" }).getAttribute("href")).toBe(
      `/seasons/${ID}?page=3`,
    );
  });

  it("still lists the Matches when its Competition cannot be read", async () => {
    answerSeason("updated", "threeMatches");
    server().answer(`/competitions/${COMPETITION_ID}`, { status: 503, body: "down", contentType: "text/plain" });

    await show();

    expect(screen.getByRole("heading", { level: 1, name: "Temporada 2025/26" })).toBeDefined();
    expect(within(screen.getByRole("table", { name: "Partidas" })).getAllByRole("row")).toHaveLength(4);
  });

  it("says in Portuguese that the Season was not found", async () => {
    server().answer(`/seasons/${ID}`, { status: 404, body: catalogExample("getSeason", "notFound", 404) });

    await show();

    expect(within(screen.getByRole("alert")).getByText("Não encontramos essa Temporada.")).toBeDefined();
  });
});
