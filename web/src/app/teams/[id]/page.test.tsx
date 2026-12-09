// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { catalogExample } from "../../../testing/catalog-contract";
import { useCatalogServer } from "../../../testing/catalog-page-server";
import TeamPage from "./page";

const server = useCatalogServer();
const ID = "3c4d5e6f-7081-4293-a4b5-c6d7e8f90a1b";
const COMPETITION_ID = "5b0b2f1e-4c3a-4d8e-9f10-2a3b4c5d6e7f";

async function show(): Promise<void> {
  render(await TeamPage({ params: Promise.resolve({ id: ID }) }));
}

function answerTeam(name: "renamed" | "neverRenamed"): void {
  server().answer(`/teams/${ID}`, { status: 200, body: { ...catalogExample("getTeam", name), id: ID } });
  server().answer(`/competitions/${COMPETITION_ID}`, {
    status: 200,
    body: catalogExample("getCompetition", "premierLeague"),
  });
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
