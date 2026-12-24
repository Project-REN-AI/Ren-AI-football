// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { describe, expect, it } from "vitest";
import { catalogExample } from "../../../testing/catalog-contract";
import { useCatalogServer } from "../../../testing/catalog-page-server";
import { FakeRouter, Routed } from "../../../testing/fake-router";
import { REPLAY_ID, replayBody } from "../../../testing/live-fixtures";
import { useLiveServer } from "../../../testing/live-page-server";
import MatchPage from "./page";

const server = useCatalogServer();
const live = useLiveServer();
const ID = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
const OTHER_ID = "0a1b2c3d-4e5f-4061-8273-94a5b6c7d8e9";
const SEASON_ID = "7d4e5f60-7182-4a93-b4c5-d6e7f8091a2b";
const COMPETITION_ID = "5b0b2f1e-4c3a-4d8e-9f10-2a3b4c5d6e7f";

const REPLAYABILITY = `GET /matches/${ID}/replayability`;
const CREATION = "POST /replays";

async function page(id: string, router: FakeRouter): Promise<ReactElement> {
  return <Routed router={router}>{await MatchPage({ params: Promise.resolve({ id }) })}</Routed>;
}

async function show(router = new FakeRouter()): Promise<void> {
  render(await page(ID, router));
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

describe("MatchPage, to watch the Replay", () => {
  const button = () => screen.queryByRole<HTMLButtonElement>("button", { name: "Assistir ao Replay" });

  async function showReplayable(router: FakeRouter): Promise<HTMLButtonElement> {
    answerMatch("finished");
    live().answer(REPLAYABILITY, { replayable: true });
    await show(router);
    return screen.findByRole<HTMLButtonElement>("button", { name: "Assistir ao Replay" });
  }

  it("creates a Replay of the Match and opens it, with its id only in the fragment", async () => {
    const router = new FakeRouter();
    live().answer(CREATION, replayBody(ID));

    fireEvent.click(await showReplayable(router));

    await waitFor(() => expect(router.addresses).toEqual([`/matches/${ID}/replay#${REPLAY_ID}`]));
    expect(live().creations).toEqual([{ match: ID }]);
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it.each([
    ["the Match cannot be replayed", (request: string) => live().answer(request, { replayable: false })],
    ["live is down", (request: string) => live().answerRaw(request, 502, "<html>Bad Gateway</html>")],
  ])("is the page without the button when %s", async (_case, answerReplayability) => {
    const router = new FakeRouter();
    answerMatch("finished");
    server().answer(`/matches/${OTHER_ID}`, {
      status: 200,
      body: { ...catalogExample("getMatch", "finished"), id: OTHER_ID },
    });
    live().answer(REPLAYABILITY, { replayable: true });
    answerReplayability(`GET /matches/${OTHER_ID}/replayability`);
    const { rerender } = render(await page(ID, router));
    const beforeTheAnswer = button();
    await screen.findByRole("button", { name: "Assistir ao Replay" });

    rerender(await page(OTHER_ID, router));

    await waitFor(() => expect(button()).toBeNull());
    expect(beforeTheAnswer).toBeNull();
    expect(detail("Resultado")).toBe("4 x 2");
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it.each([
    [422, "live.match-not-replayable", "Não dá para reproduzir essa Partida."],
    [429, "common.rate-limited", "Muitas tentativas seguidas. Aguarde um pouco e tente de novo."],
    [429, "live.too-many-replays", "Já há Replays demais em andamento. Encerre um deles e tente de novo."],
    [
      503,
      "common.dependency-unavailable",
      "Um serviço de que dependemos está fora do ar. Tente novamente em instantes.",
    ],
  ])("says why after a %i and lets the fan try again", async (status, code, message) => {
    const router = new FakeRouter();
    live().fail(CREATION, status, code);
    const watch = await showReplayable(router);

    fireEvent.click(watch);
    const alert = await screen.findByRole("alert");

    expect(alert.textContent).toContain(message);
    expect(watch.disabled).toBe(false);
    live().answer(CREATION, replayBody(ID));
    fireEvent.click(watch);
    await waitFor(() => expect(router.addresses).toHaveLength(1));
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("creates one Replay for a double click", async () => {
    const router = new FakeRouter();
    live().answer(CREATION, replayBody(ID));
    const watch = await showReplayable(router);

    fireEvent.click(watch);
    fireEvent.click(watch);

    await waitFor(() => expect(router.addresses).toHaveLength(1));
    expect(live().creations).toEqual([{ match: ID }]);
    expect(watch.disabled).toBe(true);
  });

  it("goes nowhere once the fan has left the page", async () => {
    const router = new FakeRouter();
    live().hang(CREATION);
    fireEvent.click(await showReplayable(router));
    await waitFor(() => expect(live().hanging).toBe(1));

    cleanup();

    await waitFor(() => expect(live().hanging).toBe(0));
    expect(router.addresses).toEqual([]);
    expect(button()).toBeNull();
  });
});
