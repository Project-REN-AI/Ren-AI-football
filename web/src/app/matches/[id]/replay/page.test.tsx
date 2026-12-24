// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { AppShell } from "../../../../components/shell/app-shell";
import { catalogExample } from "../../../../testing/catalog-contract";
import { useCatalogServer } from "../../../../testing/catalog-page-server";
import { goal, REPLAY_ID, replayBody } from "../../../../testing/live-fixtures";
import { useLiveServer } from "../../../../testing/live-page-server";
import ReplayPage from "./page";

const server = useCatalogServer();
const live = useLiveServer();
const ID = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
const SEASON_ID = "7d4e5f60-7182-4a93-b4c5-d6e7f8091a2b";
const COMPETITION_ID = "5b0b2f1e-4c3a-4d8e-9f10-2a3b4c5d6e7f";

afterEach(() => {
  window.location.hash = "";
});

async function show(): Promise<void> {
  window.location.hash = REPLAY_ID;
  render(<AppShell>{await ReplayPage({ params: Promise.resolve({ id: ID }) })}</AppShell>);
}

describe("ReplayPage", () => {
  it("shows the Replay of the Match inside the shell, with the credit of StatsBomb", async () => {
    server().answer(`/matches/${ID}`, { status: 200, body: { ...catalogExample("getMatch", "finished"), id: ID } });
    server().answer(`/seasons/${SEASON_ID}`, { status: 200, body: catalogExample("getSeason", "updated") });
    server().answer(`/competitions/${COMPETITION_ID}`, {
      status: 200,
      body: catalogExample("getCompetition", "premierLeague"),
    });
    live().answer(`GET /replays/${REPLAY_ID}`, replayBody(ID));
    live().answer(`GET /replays/${REPLAY_ID}/events?from=1&limit=200`, { items: [goal(1)] });

    await show();
    await waitFor(() => expect(live().streams).toHaveLength(1));
    live().streams[0]?.send({ type: "SNAPSHOT", state: "PLAYING", scoreboard: { home: 1, away: 0 }, missingEvents: 0 });

    const main = within(screen.getByRole("main"));
    await waitFor(() =>
      expect(main.getByRole("status", { name: "Placar" }).textContent).toBe("Arsenal FC 1 x 0 Chelsea FC"),
    );
    expect(main.getByRole("heading", { level: 1, name: "Replay" })).toBeDefined();
    expect(
      within(main.getByRole("navigation", { name: "Trilha" }))
        .getAllByRole("link")
        .map((link) => [link.textContent, link.getAttribute("href")]),
    ).toEqual([
      ["Competições", "/competitions"],
      ["Premier League", `/competitions/${COMPETITION_ID}`],
      ["2025/26", `/seasons/${SEASON_ID}`],
      ["Partida", `/matches/${ID}`],
    ]);
    const footer = screen.getByRole("contentinfo");
    expect(footer.textContent).toContain("Dados de eventos: StatsBomb Open Data");
    expect(within(footer).getByRole("img", { name: "StatsBomb" })).toBeDefined();
  });

  it("says that the Match was not found, without the Replay", async () => {
    server().answer(`/matches/${ID}`, { status: 404, body: catalogExample("getMatch", "notFound", 404) });

    await show();

    expect(screen.getByRole("alert").textContent).toContain("Não encontramos essa Partida.");
    expect(screen.queryByRole("status", { name: "Placar" })).toBeNull();
  });
});
