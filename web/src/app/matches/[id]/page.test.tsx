// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { catalogExample } from "../../../testing/catalog-contract";
import { useCatalogServer } from "../../../testing/catalog-page-server";
import MatchPage from "./page";

const server = useCatalogServer();
const ID = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
const SEASON_ID = "7d4e5f60-7182-4a93-b4c5-d6e7f8091a2b";
const COMPETITION_ID = "5b0b2f1e-4c3a-4d8e-9f10-2a3b4c5d6e7f";

async function show(): Promise<void> {
  render(await MatchPage({ params: Promise.resolve({ id: ID }) }));
}

function answerMatch(name: "finished" | "decidedOnPenalties" | "scheduled"): void {
  server().answer(`/matches/${ID}`, { status: 200, body: { ...catalogExample("getMatch", name), id: ID } });
  server().answer(`/seasons/${SEASON_ID}`, { status: 200, body: catalogExample("getSeason", "updated") });
  server().answer(`/competitions/${COMPETITION_ID}`, {
    status: 200,
    body: catalogExample("getCompetition", "premierLeague"),
  });
}

function detail(term: string): string | null {
  const shown = screen.getByText(term, { selector: "dt" }).nextElementSibling;
  return shown?.textContent ?? null;
}

describe("MatchPage", () => {
  it("shows when the Match starts in Brasília time, its state and its result", async () => {
    answerMatch("finished");

    await show();

    expect(screen.getByRole("heading", { level: 1, name: "Partida" })).toBeDefined();
    expect(detail("Data e hora")).toBe("15/08/2025 16:00 (horário de Brasília)");
    expect(detail("Estado")).toBe("Encerrada");
    expect(detail("Resultado")).toBe("4 x 2");
  });

  it("shows each Team by the name it had when the Match starts, as a link to the Team", async () => {
    answerMatch("finished");

    await show();

    expect(detail("Mandante")).toBe("Arsenal FC");
    expect(detail("Visitante")).toBe("Chelsea FC");
    expect(screen.getByRole("link", { name: "Arsenal FC" }).getAttribute("href")).toBe(
      "/teams/3c4d5e6f-7081-4293-a4b5-c6d7e8f90a1b",
    );
    expect(screen.getByRole("link", { name: "Chelsea FC" }).getAttribute("href")).toBe(
      "/teams/4d5e6f70-8192-43a4-b5c6-d7e8f90a1b2c",
    );
  });

  it("shows the shoot-out of a Match decided on penalties", async () => {
    answerMatch("decidedOnPenalties");

    await show();

    expect(detail("Resultado")).toBe("1 x 1 (prorrogação 0 x 0, pênaltis 4 x 3)");
  });

  it("says a Match not played yet has no result", async () => {
    answerMatch("scheduled");

    await show();

    expect(detail("Estado")).toBe("Agendada");
    expect(detail("Resultado")).toBe("Sem Resultado ainda");
  });

  it("leads back to its Season and its Competition through the trail", async () => {
    answerMatch("finished");

    await show();

    const trail = within(screen.getByRole("navigation", { name: "Trilha" }));
    expect(trail.getByRole("link", { name: "Premier League" }).getAttribute("href")).toBe(
      `/competitions/${COMPETITION_ID}`,
    );
    expect(trail.getByRole("link", { name: "2025/26" }).getAttribute("href")).toBe(`/seasons/${SEASON_ID}`);
  });

  it("says in Portuguese that the Match was not found", async () => {
    server().answer(`/matches/${ID}`, { status: 404, body: catalogExample("getMatch", "notFound", 404) });

    await show();

    expect(within(screen.getByRole("alert")).getByText("Não encontramos essa Partida.")).toBeDefined();
  });

  it("still shows the Match when its Season cannot be read", async () => {
    answerMatch("finished");
    server().answer(`/seasons/${SEASON_ID}`, { status: 503, body: "down", contentType: "text/plain" });

    await show();

    expect(detail("Resultado")).toBe("4 x 2");
    expect(
      within(screen.getByRole("navigation", { name: "Trilha" })).queryByRole("link", { name: "2025/26" }),
    ).toBeNull();
  });
});
