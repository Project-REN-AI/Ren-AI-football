// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { catalogExample } from "../../testing/catalog-contract";
import { useCatalogServer } from "../../testing/catalog-page-server";
import CompetitionsPage from "./page";

const server = useCatalogServer();

function example(name: string): Record<string, unknown> {
  return catalogExample("listCompetitions", name);
}

async function show(searchParams: Record<string, string> = {}): Promise<void> {
  render(await CompetitionsPage({ searchParams: Promise.resolve(searchParams) }));
}

describe("CompetitionsPage", () => {
  it("lists each Competition with its area, linked to its Seasons", async () => {
    server().answer("/competitions?offset=0&limit=50", { status: 200, body: example("twoCompetitions") });

    await show();

    expect(screen.getByRole("heading", { level: 1, name: "Competições" })).toBeDefined();
    const rows = within(screen.getByRole("table", { name: "Competições" })).getAllByRole("row");
    expect(rows.map((row) => row.textContent)).toEqual([
      "CompetiçãoÁrea",
      "Campeonato Brasileiro Série ABrazil",
      "Premier LeagueEngland",
    ]);
    expect(screen.getByRole("link", { name: "Premier League" }).getAttribute("href")).toBe(
      "/competitions/5b0b2f1e-4c3a-4d8e-9f10-2a3b4c5d6e7f",
    );
  });

  it("says in words that the catalog has no Competition yet", async () => {
    server().answer("/competitions?offset=0&limit=50", { status: 200, body: example("empty") });

    await show();

    expect(screen.getByRole("status").textContent).toBe("Nenhuma Competição no catálogo ainda.");
    expect(screen.queryByRole("table")).toBeNull();
  });

  it("reads the page it is asked for and links to the pages around it", async () => {
    server().answer("/competitions?offset=50&limit=50", {
      status: 200,
      body: { ...example("twoCompetitions"), offset: 50, total: 120 },
    });

    await show({ page: "2" });

    const pagination = screen.getByRole("navigation", { name: "Paginação" });
    expect(within(pagination).getByText("2").getAttribute("aria-current")).toBe("page");
    expect(within(pagination).getByRole("link", { name: "Anterior" }).getAttribute("href")).toBe(
      "/competitions?page=1",
    );
    expect(within(pagination).getByRole("link", { name: "Próxima" }).getAttribute("href")).toBe("/competitions?page=3");
  });

  it("answers not found for a page past the last one", async () => {
    server().answer("/competitions?offset=100&limit=50", {
      status: 200,
      body: { ...example("empty"), offset: 100, total: 2 },
    });

    await expect(CompetitionsPage({ searchParams: Promise.resolve({ page: "3" }) })).rejects.toMatchObject({
      digest: "NEXT_HTTP_ERROR_FALLBACK;404",
    });
  });

  it("says in Portuguese that the catalog is out when it does not answer", async () => {
    server().answer("/competitions?offset=0&limit=50", { status: 503, body: "down", contentType: "text/plain" });

    await show();

    expect(screen.getByRole("alert").textContent).toContain(
      "Um serviço de que dependemos está fora do ar. Tente novamente em instantes.",
    );
  });
});
