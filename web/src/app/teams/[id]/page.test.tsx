// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { catalogExample } from "../../../testing/catalog-contract";
import { useCatalogServer } from "../../../testing/catalog-page-server";
import TeamPage from "./page";

const server = useCatalogServer();
const ID = "3c4d5e6f-7081-4293-a4b5-c6d7e8f90a1b";
const COMPETITION_ID = "5b0b2f1e-4c3a-4d8e-9f10-2a3b4c5d6e7f";
const LATEST_SEASON_ID = "7d4e5f60-7182-4a93-b4c5-d6e7f8091a2b";
const EARLIER_SEASON_ID = "3e2d1c0b-9a8f-4e7d-a6c5-b4a392817f6e";

async function show(searchParams: Record<string, string> = {}): Promise<void> {
  render(await TeamPage({ params: Promise.resolve({ id: ID }), searchParams: Promise.resolve(searchParams) }));
}

function squadPath(season: string): string {
  return `/teams/${ID}/squad?season=${season}&offset=0&limit=50`;
}

function answerSquad(season: string, body: unknown = catalogExample("listTeamSquad", "squad")): void {
  server().answer(squadPath(season), { status: 200, body });
}

const EMPTY_SQUAD = { items: [], offset: 0, limit: 50, total: 0 };

function notFoundProblem(code: string): Record<string, unknown> {
  return {
    ...catalogExample("getTeam", "notFound", 404),
    type: `https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/${code}.md`,
    code,
  };
}

function answerTeam(name: "renamed" | "neverRenamed"): void {
  server().answer(`/teams/${ID}`, { status: 200, body: { ...catalogExample("getTeam", name), id: ID } });
  server().answer(`/competitions/${COMPETITION_ID}`, {
    status: 200,
    body: catalogExample("getCompetition", "premierLeague"),
  });
  answerSquad(LATEST_SEASON_ID);
}

function section(name: string): ReturnType<typeof within> {
  return within(screen.getByRole("region", { name }));
}

describe("TeamPage", () => {
  it("shows the current name of the Team and since when it is in force", async () => {
    answerTeam("renamed");

    await show();

    expect(screen.getByRole("heading", { level: 1, name: "Arsenal" })).toBeDefined();
    expect(screen.getByText("Nome atual desde 10/01/2026")).toBeDefined();
  });

  it("lists the former names, the latest first, each with its period in Brasília time", async () => {
    answerTeam("renamed");

    await show();

    const names = within(screen.getByRole("list", { name: "Nomes anteriores" })).getAllByRole("listitem");
    expect(names.map((name) => name.textContent)).toEqual([
      "Arsenal FCde 01/07/2025 até 10/01/2026",
      "Woolwich Arsenalde 01/07/2024 até 01/07/2025",
    ]);
  });

  it("says the Team never had another name", async () => {
    answerTeam("neverRenamed");

    await show();

    expect(screen.getByRole("heading", { level: 1, name: "Chelsea FC" })).toBeDefined();
    expect(section("Nomes anteriores").getByRole("status").textContent).toBe("Nenhum nome anterior.");
    expect(screen.queryByRole("list", { name: "Nomes anteriores" })).toBeNull();
  });

  it("lists the Seasons it plays in, each a link to the Season and to its Competition", async () => {
    answerTeam("renamed");

    await show();

    const table = within(screen.getByRole("table", { name: "Temporadas" }));
    expect(table.getAllByRole("row").map((row) => row.textContent)).toEqual([
      "TemporadaCompetição",
      "2025/26Premier League",
      "2024/25Premier League",
    ]);
    expect(table.getByRole("link", { name: "2025/26" }).getAttribute("href")).toBe(
      "/seasons/7d4e5f60-7182-4a93-b4c5-d6e7f8091a2b",
    );
    expect(table.getAllByRole("link", { name: "Premier League" })[0]?.getAttribute("href")).toBe(
      `/competitions/${COMPETITION_ID}`,
    );
  });

  it("still lists the Seasons when their Competition cannot be read, and says why it is missing", async () => {
    answerTeam("renamed");
    server().answer(`/competitions/${COMPETITION_ID}`, { status: 503, body: "down", contentType: "text/plain" });

    await show();

    const table = within(screen.getByRole("table", { name: "Temporadas" }));
    expect(table.getAllByRole("row").map((row) => row.textContent)).toEqual([
      "TemporadaCompetição",
      "2025/26—",
      "2024/25—",
    ]);
    expect(section("Temporadas").getByRole("alert").textContent).toBe(
      "Um serviço de que dependemos está fora do ar. Tente novamente em instantes.",
    );
  });

  it("says the Team plays in no Season yet", async () => {
    answerTeam("neverRenamed");

    await show();

    expect(section("Temporadas").getByRole("status").textContent).toBe("Nenhuma Temporada deste Time.");
  });

  it("lists the Squad of the latest Season, each Player a link to the Player", async () => {
    answerTeam("renamed");

    await show();

    const table = within(section("Elenco").getByRole("table", { name: "Elenco" }));
    expect(table.getAllByRole("row").map((row) => row.textContent)).toEqual([
      "CamisaJogadorPosição",
      "7Bukayo SakaRight Wing",
      "—Declan Rice—",
    ]);
    expect(table.getByRole("link", { name: "Bukayo Saka" }).getAttribute("href")).toBe(
      "/players/5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d",
    );
  });

  it("links each Season of the Team to its Squad and marks the one shown", async () => {
    answerTeam("renamed");

    await show();

    const seasons = within(screen.getByRole("navigation", { name: "Temporadas do Elenco" })).getAllByRole("link");
    expect(
      seasons.map((season) => [season.textContent, season.getAttribute("href"), season.getAttribute("aria-current")]),
    ).toEqual([
      ["2025/26", `/teams/${ID}?season=${LATEST_SEASON_ID}`, "page"],
      ["2024/25", `/teams/${ID}?season=${EARLIER_SEASON_ID}`, null],
    ]);
  });

  it("shows the Squad of the Season the search asks for", async () => {
    answerTeam("renamed");
    answerSquad(EARLIER_SEASON_ID, {
      items: [{ player: { id: "6f708192-a3b4-45c6-97d8-f90a1b2c3d4e", name: "Declan Rice" }, shirtNumber: 41 }],
      offset: 0,
      limit: 50,
      total: 1,
    });

    await show({ season: EARLIER_SEASON_ID });

    const navigation = within(screen.getByRole("navigation", { name: "Temporadas do Elenco" }));
    expect(navigation.getByRole("link", { name: "2024/25" }).getAttribute("aria-current")).toBe("page");
    expect(navigation.getByRole("link", { name: "2025/26" }).getAttribute("aria-current")).toBeNull();
    const table = within(screen.getByRole("table", { name: "Elenco" }));
    expect(table.getAllByRole("row").map((row) => row.textContent)).toEqual(["CamisaJogadorPosição", "41Declan Rice—"]);
  });

  it("says the Squad of the Season has no Player", async () => {
    answerTeam("renamed");
    answerSquad(LATEST_SEASON_ID, EMPTY_SQUAD);

    await show();

    expect(section("Elenco").getByRole("status").textContent).toBe("Nenhum Jogador no Elenco desta Temporada.");
    expect(screen.queryByRole("table", { name: "Elenco" })).toBeNull();
  });

  it("says in Portuguese, inside the Squad, that the Season was not found", async () => {
    answerTeam("renamed");
    server().answer(squadPath(EARLIER_SEASON_ID), { status: 404, body: notFoundProblem("catalog.season-not-found") });

    await show({ season: EARLIER_SEASON_ID });

    expect(within(section("Elenco").getByRole("alert")).getByText("Não encontramos essa Temporada.")).toBeDefined();
    expect(screen.getByRole("table", { name: "Temporadas" })).toBeDefined();
  });

  it("has no Squad when the Team plays in no Season", async () => {
    answerTeam("neverRenamed");

    await show();

    expect(screen.queryByRole("region", { name: "Elenco" })).toBeNull();
  });

  it("says in Portuguese that the Team was not found, with the trace id for the support", async () => {
    server().answer(`/teams/${ID}`, { status: 404, body: catalogExample("getTeam", "notFound", 404) });

    await show();

    expect(screen.getByRole("heading", { level: 1, name: "Time" })).toBeDefined();
    const alert = within(screen.getByRole("alert"));
    expect(alert.getByText("Não encontramos esse Time.")).toBeDefined();
    expect(alert.getByText("4bf92f3577b34da6a3ce929d0e0e4736")).toBeDefined();
  });

  it("says in Portuguese that the catalog is down", async () => {
    server().answer(`/teams/${ID}`, { status: 503, body: "down", contentType: "text/plain" });

    await show();

    expect(
      within(screen.getByRole("alert")).getByText(
        "Um serviço de que dependemos está fora do ar. Tente novamente em instantes.",
      ),
    ).toBeDefined();
  });
});
