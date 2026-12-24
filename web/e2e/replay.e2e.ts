// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { expect, test } from "@playwright/test";
import { REPLAY_ID } from "../src/testing/live-fixtures";
import { LiveServer, type LiveStream } from "../src/testing/live-server";
import { MATCH_ID, SYNTHETIC_MATCH, syntheticReplay } from "./live-stub/synthetic-match";

const LIVE_PORT = Number(process.env["REN_FOOTBALL_LIVE_PORT"] ?? 8085);
const GOAL = "Gol de Lia Duarte (Arsenal FC)";

let live: LiveServer;

test.beforeEach(async ({ baseURL }) => {
  live = await LiveServer.start({ origin: new URL(baseURL ?? "").origin, port: LIVE_PORT });
  live.answer(`GET /matches/${MATCH_ID}/replayability`, { replayable: true });
  live.answer("POST /replays", syntheticReplay("PAUSED"));
  live.answer(`GET /replays/${REPLAY_ID}`, syntheticReplay("PLAYING"));
  live.answer(`GET /replays/${REPLAY_ID}/events?from=1&limit=200`, { items: [] });
});

test.afterEach(() => live.stop());

async function connection(count: number): Promise<LiveStream> {
  await expect.poll(() => live.streams.length).toBe(count);
  const stream = live.streams.at(-1);
  if (stream === undefined) throw new Error("no connection");
  return stream;
}

function play(stream: LiveStream, from: number, to: number): void {
  for (const event of SYNTHETIC_MATCH.slice(from - 1, to)) stream.send({ type: "EVENT", ...event });
}

function recordAlerts(): void {
  new MutationObserver(() => {
    const alert = document.querySelector("[role=alert]");
    if (alert !== null) document.documentElement.dataset["alerted"] = alert.textContent ?? "";
  }).observe(document, { childList: true, subtree: true });
}

test(
  "a fan watches the Replay of a Match, loses the connection and goes on from where it was",
  { tag: "@integration" },
  async ({ page }) => {
    await page.addInitScript(recordAlerts);
    await page.goto(`/matches/${MATCH_ID}`);
    await page.getByRole("button", { name: "Assistir ao Replay" }).click();
    await expect(page).toHaveURL(`/matches/${MATCH_ID}/replay#${REPLAY_ID}`);
    await expect(page.getByRole("heading", { level: 1, name: "Replay" })).toBeVisible();
    expect(live.creations).toEqual([{ match: MATCH_ID }]);

    const first = await connection(1);
    first.send({ type: "SNAPSHOT", state: "PLAYING", scoreboard: { home: 0, away: 0 } });
    play(first, 1, 5);
    const scoreboard = page.getByRole("status", { name: "Placar" });
    const moments = page.getByRole("list", { name: "Linha do tempo" }).getByRole("listitem");
    await expect(scoreboard).toHaveText("Arsenal FC 1 x 0 Chelsea FC");
    await expect(page.getByRole("timer", { name: "Relógio" })).toHaveText("12:41 1º tempo");
    await expect(moments).toHaveText([`${GOAL}1º tempo, 12:41`, "Início do 1º tempo1º tempo, 00:00"]);

    first.drop();
    await expect(page.getByRole("status", { name: "Conexão" })).toHaveText("Reconectando…");
    const second = await connection(2);
    second.send({ type: "SNAPSHOT", state: "PLAYING", scoreboard: { home: 1, away: 0 } });
    play(second, 5, 7);

    await expect(page.getByRole("timer", { name: "Relógio" })).toHaveText("27:30 1º tempo");
    expect(second.after).toBe(5);
    await expect(moments).toHaveText([
      "Cartão amarelo para Caio Telles (Chelsea FC)1º tempo, 27:30",
      `${GOAL}1º tempo, 12:41`,
      "Início do 1º tempo1º tempo, 00:00",
    ]);
    await expect(page.getByRole("log", { name: "Momentos principais" }).getByText(GOAL)).toHaveCount(1);
    await expect(scoreboard).toHaveText("Arsenal FC 1 x 0 Chelsea FC");
    await expect(page.getByRole("contentinfo").getByRole("img", { name: "StatsBomb" })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.dataset["alerted"])).toBeUndefined();
  },
);
