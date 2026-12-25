// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { expect, type Locator, type Page, test } from "@playwright/test";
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
  live.host(syntheticReplay("PLAYING"));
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

function mark(page: Page, title: string): Locator {
  return page
    .getByRole("img", { name: "Campo" })
    .locator("title", { hasText: new RegExp(`^${title}$`) })
    .locator("..");
}

async function watchFromTheStart(page: Page): Promise<LiveStream> {
  await page.goto(`/matches/${MATCH_ID}/replay#${REPLAY_ID}`);
  const stream = await connection(1);
  stream.send({ type: "SNAPSHOT", state: "PLAYING", scoreboard: { home: 0, away: 0 }, missingEvents: 0 });
  return stream;
}

test(
  "a fan sees on the pitch where the play happens and the players around it",
  { tag: "@integration" },
  async ({ page }) => {
    const stream = await watchFromTheStart(page);
    const pitch = page.getByRole("img", { name: "Campo" });

    play(stream, 1, 5);
    await expect(pitch).toHaveAccessibleDescription(
      "Gol de Lia Duarte (Arsenal FC), no ataque, pelo centro " +
        "Quadro 360: Arsenal FC com 3 jogadores e Chelsea FC com 2 jogadores na imagem",
    );
    await expect(mark(page, "Evento atual")).toHaveAttribute("transform", "translate(108 40)");
    await expect(mark(page, "Goleiro do time Chelsea FC")).toHaveAttribute("transform", "translate(118 41)");
    await expect(mark(page, "Jogador do time Arsenal FC")).toHaveCount(2);

    play(stream, 6, 7);
    await expect(mark(page, "Evento atual")).toHaveAttribute("transform", "translate(80 60)");
    await expect(mark(page, "Jogador do time Chelsea FC")).toHaveAttribute("transform", "translate(90 46)");
    await expect(mark(page, "Jogador do time Arsenal FC")).toHaveCount(2);
    await expect(mark(page, "Goleiro do time Chelsea FC")).toHaveCount(0);
  },
);

for (const { motion, animation } of [
  { motion: "no-preference", animation: "mark-in" },
  { motion: "reduce", animation: "none" },
] as const) {
  test(
    `the mark of the current event enters with the animation ${animation} when the fan's motion is ${motion}`,
    { tag: "@integration" },
    async ({ page }) => {
      await page.emulateMedia({ reducedMotion: motion });
      const stream = await watchFromTheStart(page);

      play(stream, 1, 5);

      await expect(mark(page, "Evento atual").locator("circle").last()).toHaveCSS("animation-name", animation);
    },
  );
}

test(
  "the mark of the current event is whole from its first frame, however soon the next event comes",
  { tag: "@integration" },
  async ({ page }) => {
    const stream = await watchFromTheStart(page);
    play(stream, 1, 5);

    const { opacity, scale } = await mark(page, "Evento atual")
      .locator("circle")
      .last()
      .evaluate((ring: SVGElement) => {
        ring.style.animation = "none";
        const settled = ring.getBoundingClientRect().width;
        ring.style.animation = "";
        const [entrance] = ring.getAnimations();
        if (entrance === undefined) throw new Error("no entrance");
        entrance.pause();
        entrance.currentTime = 0;
        return { opacity: getComputedStyle(ring).opacity, scale: ring.getBoundingClientRect().width / settled };
      });

    expect(opacity).toBe("1");
    expect(scale).toBeGreaterThan(1);
  },
);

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
    first.send({ type: "SNAPSHOT", state: "PLAYING", scoreboard: { home: 0, away: 0 }, missingEvents: 0 });
    play(first, 1, 5);
    const scoreboard = page.getByRole("status", { name: "Placar" });
    const moments = page.getByRole("list", { name: "Linha do tempo" }).getByRole("listitem");
    await expect(scoreboard).toHaveText("Arsenal FC 1 x 0 Chelsea FC");
    await expect(page.getByRole("timer", { name: "Relógio" })).toHaveText("12:41 1º tempo");
    await expect(moments).toHaveText([`${GOAL}1º tempo, 12:41`, "Início do 1º tempo1º tempo, 00:00"]);

    first.drop();
    await expect(page.getByRole("status", { name: "Conexão" })).toHaveText("Reconectando…");
    const second = await connection(2);
    second.send({ type: "SNAPSHOT", state: "PLAYING", scoreboard: { home: 1, away: 0 }, missingEvents: 0 });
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

test(
  "a fan pauses, goes back before the goal, returns to the live point and ends the Replay, all with the keyboard",
  { tag: "@integration" },
  async ({ page }) => {
    for (const [position, { scoreboard }] of SYNTHETIC_MATCH.slice(0, 7).entries()) {
      const index = position + 1;
      live.answer(`GET /replays/${REPLAY_ID}/scoreboard?index=${index}`, { index, ...scoreboard });
    }
    const stream = await watchFromTheStart(page);
    play(stream, 1, 7);
    const scoreboard = page.getByRole("status", { name: "Placar" });
    const point = page.getByRole("status", { name: "Ponto exibido" });
    const slider = page.getByRole("slider", { name: "Ponto da Partida" });
    const button = (name: string) => page.getByRole("button", { name, exact: true });
    await expect(slider).toHaveValue("7");

    async function reach(control: Locator): Promise<void> {
      await expect(async () => {
        await page.keyboard.press("Tab");
        await expect(control).toBeFocused({ timeout: 50 });
      }).toPass({ intervals: [0], timeout: 10_000 });
      await expect(control).toHaveCSS("outline-style", "solid");
      await expect(control).toHaveCSS("outline-width", "2px");
    }

    await reach(button("Pausar"));
    await page.keyboard.press("Enter");
    await expect(button("Retomar")).toBeFocused();
    await expect(page.getByText("Pausado")).toBeVisible();
    await reach(button("10x"));
    await page.keyboard.press("Space");
    await expect(button("10x")).toHaveAttribute("aria-pressed", "true");
    await expect(button("10x")).toBeFocused();

    await reach(slider);
    for (const index of ["6", "5", "4"]) {
      await page.keyboard.press("ArrowLeft");
      await expect(slider).toHaveValue(index);
    }
    await expect(scoreboard).toHaveText("Arsenal FC 0 x 0 Chelsea FC");
    await expect(slider).toHaveAttribute("aria-valuetext", "03:18 1º tempo");
    await expect(point).toHaveText("No passado");
    await page.keyboard.press("ArrowRight");
    await expect(scoreboard).toHaveText("Arsenal FC 1 x 0 Chelsea FC");
    await page.keyboard.press("Home");
    await expect(slider).toHaveValue("1");
    await expect(scoreboard).toHaveText("Arsenal FC 0 x 0 Chelsea FC");
    play(stream, 8, 8);
    await expect(slider).toHaveAttribute("max", "8");
    await expect(slider).toHaveValue("1");
    await page.keyboard.press("End");
    await expect(slider).toHaveValue("8");
    await expect(point).toHaveText("Ao vivo");
    await expect(scoreboard).toHaveText("Arsenal FC 1 x 0 Chelsea FC");

    await page.keyboard.press("Home");
    await expect(scoreboard).toHaveText("Arsenal FC 0 x 0 Chelsea FC");
    await reach(button("Voltar ao vivo"));
    await page.keyboard.press("Enter");
    await expect(scoreboard).toHaveText("Arsenal FC 1 x 0 Chelsea FC");
    await expect(button("Voltar ao vivo")).toBeFocused();

    await expect(async () => {
      await page.keyboard.press("Shift+Tab");
      await expect(button("Encerrar")).toBeFocused({ timeout: 50 });
    }).toPass({ intervals: [0], timeout: 10_000 });
    const confirmation = page.getByRole("alertdialog", { name: "Encerrar o Replay?" });
    await page.keyboard.press("Enter");
    await expect(confirmation).toHaveAccessibleDescription("O Replay termina e não pode ser retomado.");
    await expect(button("Cancelar")).toBeFocused();
    await page.keyboard.press("Escape");
    await expect(confirmation).toBeHidden();
    await expect(button("Encerrar")).toBeFocused();
    expect(live.hosted(REPLAY_ID)).toMatchObject({ state: "PAUSED" });
    await page.keyboard.press("Enter");
    await expect(button("Cancelar")).toBeFocused();
    await page.keyboard.press("Tab");
    await expect(button("Encerrar Replay")).toBeFocused();
    await page.keyboard.press("Enter");
    await expect(confirmation).toBeHidden();
    await expect(page.getByText("Encerrado")).toBeVisible();
    await expect(button("Encerrar")).toBeFocused();
    await expect(button("Ir para o fim")).toBeVisible();
    expect(live.hosted(REPLAY_ID)).toMatchObject({ state: "ENDED", speed: 10 });
  },
);

test(
  "clicking Encerrar twice, even with the pointer moving, only asks when the button that confirms opens under it",
  { tag: "@integration" },
  async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 568 });
    await watchFromTheStart(page);
    const end = page.getByRole("button", { name: "Encerrar", exact: true });
    const confirm = page.getByRole("button", { name: "Encerrar Replay" });
    await expect(end).toHaveAttribute("aria-disabled", "false");
    const pointed = await end.boundingBox();
    if (pointed === null) throw new Error("no button to point at");
    const [x, y] = [pointed.x + pointed.width / 2, pointed.y + pointed.height / 2];

    await page.mouse.click(x, y);
    await page.mouse.click(x + 4, y);

    await expect(confirm).toBeVisible();
    const underneath = await confirm.evaluate(
      (button, [left, top]) => button.contains(document.elementFromPoint(left, top)),
      [x, y] as const,
    );
    expect(underneath).toBe(true);
    await expect(page.getByText("Em reprodução")).toBeVisible();
    expect(live.hosted(REPLAY_ID).state).toBe("PLAYING");

    await expect(async () => {
      await page.mouse.click(x, y);
      await expect(confirm).toBeHidden({ timeout: 50 });
    }).toPass({ timeout: 10_000 });
    await expect(page.getByText("Encerrado")).toBeVisible();
  },
);

test(
  "a fan is warned that a goal is missing, sees it come late in its place, and the warning go",
  { tag: "@integration" },
  async ({ page }) => {
    const stream = await watchFromTheStart(page);
    const scoreboard = page.getByRole("status", { name: "Placar" });
    const notice = page.getByRole("status", { name: "Aviso de lacuna" });
    const moments = page.getByRole("list", { name: "Linha do tempo" }).getByRole("listitem");
    const start = "Início do 1º tempo1º tempo, 00:00";
    const card = "Cartão amarelo para Caio Telles (Chelsea FC)1º tempo, 27:30";
    live.answer(`GET /replays/${REPLAY_ID}/scoreboard?index=7`, { index: 7, home: 1, away: 0 });
    const [late, ...after] = SYNTHETIC_MATCH.slice(4, 7);

    play(stream, 1, 4);
    for (const { event } of after) stream.send({ type: "EVENT", event, scoreboard: { home: 0, away: 0 } });
    await expect(moments).toHaveText([card, start]);
    await expect(notice).toHaveText("");
    stream.send({ type: "GAP", missingEvents: 1 });
    await expect(notice).toHaveText("Falta 1 evento. O Placar e a linha do tempo podem estar incompletos.");
    await expect(scoreboard).toHaveText("Arsenal FC 0 x 0 Chelsea FC");

    stream.send({ type: "EVENT", ...late });
    stream.send({ type: "GAP", missingEvents: 0 });

    await expect(notice).toHaveText("");
    await expect(scoreboard).toHaveText("Arsenal FC 1 x 0 Chelsea FC");
    await expect(moments).toHaveText([card, `${GOAL}1º tempo, 12:41`, start]);
  },
);
