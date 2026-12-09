// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { catalogExample } from "../../../testing/catalog-contract";
import { useCatalogServer } from "../../../testing/catalog-page-server";
import CompetitionPage from "./page";

const server = useCatalogServer();
const ID = "5b0b2f1e-4c3a-4d8e-9f10-2a3b4c5d6e7f";

async function show(searchParams: Record<string, string> = {}): Promise<void> {
  render(await CompetitionPage({ params: Promise.resolve({ id: ID }), searchParams: Promise.resolve(searchParams) }));
}

function answerCompetition(): void {
  server().answer(`/competitions/${ID}`, { status: 200, body: catalogExample("getCompetition", "premierLeague") });
}

describe("CompetitionPage", () => {
  it("lists the Seasons of the Competition, the latest first, each linked to its Matches", async () => {
    answerCompetition();
    server().answer(`/competitions/${ID}/seasons?offset=0&limit=50`, {
      status: 200,
      body: catalogExample("listCompetitionSeasons", "twoSeasons"),
    });

    await show();

    expect(screen.getByRole("heading", { level: 1, name: "Premier League" })).toBeDefined();
    const trail = screen.getByRole("navigation", { name: "Trilha" });
    expect(within(trail).getByRole("link", { name: "Competições" }).getAttribute("href")).toBe("/competitions");
    const rows = within(screen.getByRole("table", { name: "Temporadas" })).getAllByRole("row");
    expect(rows.map((row) => row.textContent)).toEqual([
      "TemporadaInícioFim",
      "2025/2615/08/202524/05/2026",
      "2024/2516/08/202425/05/2025",
    ]);
    expect(screen.getByRole("link", { name: "2025/26" }).getAttribute("href")).toBe(
      "/seasons/7d4e5f60-7182-4a93-b4c5-d6e7f8091a2b",
    );
  });

  it("says in words that the Competition has no Season", async () => {
    answerCompetition();
    server().answer(`/competitions/${ID}/seasons?offset=0&limit=50`, {
      status: 200,
      body: catalogExample("listCompetitionSeasons", "empty"),
    });

    await show();

    expect(screen.getByRole("status").textContent).toBe("Nenhuma Temporada nesta Competição.");
  });

  it("pages through the Seasons", async () => {
    answerCompetition();
    server().answer(`/competitions/${ID}/seasons?offset=50&limit=50`, {
      status: 200,
      body: { ...catalogExample("listCompetitionSeasons", "twoSeasons"), offset: 50, total: 52 },
    });

    await show({ page: "2" });

    const pagination = screen.getByRole("navigation", { name: "Paginação" });
    expect(within(pagination).getByRole("link", { name: "Anterior" }).getAttribute("href")).toBe(
      `/competitions/${ID}?page=1`,
    );
  });

  it("says in Portuguese that the Competition was not found, with the trace id for the support", async () => {
    const notFound = catalogExample("getCompetition", "notFound", 404);
    server().answer(`/competitions/${ID}`, { status: 404, body: notFound });
    server().answer(`/competitions/${ID}/seasons?offset=0&limit=50`, { status: 404, body: notFound });

    await show();

    const alert = screen.getByRole("alert");
    expect(within(alert).getByText("Não encontramos essa Competição.")).toBeDefined();
    expect(within(alert).getByText("Detalhes para o suporte")).toBeDefined();
    expect(within(alert).getByText("4bf92f3577b34da6a3ce929d0e0e4736")).toBeDefined();
    expect(screen.queryByRole("table")).toBeNull();
  });
});
