// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { captureConsoleErrors } from "../../testing/capture-console-errors";
import { FakeTimer } from "../../testing/fake-timer";
import { carry, goal, matchEvent, pass, REPLAY_ID, replayBody, shot } from "../../testing/live-fixtures";
import { useLiveServer } from "../../testing/live-page-server";
import type { LiveStream } from "../../testing/live-server";
import {
  announced,
  eventMessage,
  gapMessage,
  historyFrom,
  MATCH,
  NOT_FOUND,
  onThePitch,
  scoreboardAt,
  snapshot,
  status,
  timeline,
} from "../../testing/replay-page";
import { ReplayScreen } from "./replay-screen";

const OTHER_MATCH = "0a1b2c3d-4e5f-4061-8273-94a5b6c7d8e9";
const OTHER_REPLAY = "1f2e3d4c-5b6a-4798-8897-a6b5c4d3e2f1";

const GAP = "Aviso de lacuna";
const ONE_MISSING = "Falta 1 evento. O Placar e a linha do tempo podem estar incompletos.";
const PITCH_NOTICE = "Aviso do campo";
const PLAYERS_NEVER_SHOWN = "A posição dos jogadores não está disponível nesta Partida.";
const TWO_MISSING = "Faltam 2 eventos. O Placar e a linha do tempo podem estar incompletos.";

const live = useLiveServer();
let timer: FakeTimer;

beforeEach(() => {
  timer = new FakeTimer();
});

afterEach(() => {
  window.location.hash = "";
});

function openReplay(hash = REPLAY_ID): { readonly unmount: () => void } {
  window.location.hash = hash;
  return render(
    <ReplayScreen liveUrl={live().baseUrl} match={MATCH} homeTeam="Aurora" awayTeam="Boreal" timer={timer} />,
  );
}

function answerReplay({
  items = [],
  replay = REPLAY_ID,
  overrides = {},
}: { items?: unknown[]; replay?: string; overrides?: Readonly<Record<string, unknown>> } = {}): void {
  live().answer(`GET /replays/${replay}`, replayBody(MATCH, { id: replay, ...overrides }));
  live().answer(historyFrom(1, replay), { items });
}

async function stream(count = 1): Promise<LiveStream> {
  await waitFor(() => expect(live().streams).toHaveLength(count));
  const latest = live().streams.at(-1);
  if (latest === undefined) throw new Error("no stream");
  return latest;
}

function silenced(region: HTMLElement): boolean {
  return region.closest('[aria-live="off"]') !== null;
}

async function openedStream(items: unknown[] = []): Promise<LiveStream> {
  answerReplay({ items });
  openReplay();
  const opened = await stream();
  opened.send(snapshot());
  await waitFor(() => expect(status("Placar")).toBe("Aurora 0 x 0 Boreal"));
  return opened;
}

async function waitBeforeReconnecting(milliseconds: number, connections: number): Promise<LiveStream> {
  await waitFor(() => expect(timer.pending).toBe(1));
  act(() => timer.advance(milliseconds - 1));
  expect(timer.pending).toBe(1);
  act(() => timer.advance(1));
  return stream(connections);
}

describe("ReplayScreen, as the Replay plays", () => {
  it("shows the Scoreboard, the clock, the state and the key moments, the latest first", async () => {
    const opened = await openedStream();

    opened.send(eventMessage(matchEvent(1, { type: "PERIOD_START", second: 0 })));
    opened.send(eventMessage(goal(2, { minute: 23, second: 5 }), 1));
    opened.send(eventMessage(pass(3, { minute: 24, second: 15 }), 1));

    await waitFor(() => expect(screen.getByRole("timer", { name: "Relógio" }).textContent).toBe("24:15 1º tempo"));
    expect(status("Placar")).toBe("Aurora 1 x 0 Boreal");
    expect(screen.getByText("Em reprodução")).toBeDefined();
    expect(timeline()).toEqual(["Gol de Lia Duarte (Aurora)1º tempo, 23:05", "Início do 1º tempo1º tempo, 00:00"]);
    expect(status("Conexão")).toBe("");
    expect(opened.received).toEqual([]);
  });

  it("says there is no key moment yet, and has the live region from the start", () => {
    answerReplay();

    openReplay();

    expect(screen.getByText("Nenhum momento principal ainda.")).toBeDefined();
    expect(announced()).toEqual([]);
    expect(silenced(screen.getByRole("log", { name: "Momentos principais" }))).toBe(false);
    expect(silenced(screen.getByRole("status", { name: "Placar" }))).toBe(false);
    expect(status("Placar")).toBe("Aurora x Boreal");
    expect(status("Conexão")).toBe("Conectando…");
  });

  it("announces each key moment once, and never a pass or a carry", async () => {
    const opened = await openedStream();

    opened.send(eventMessage(pass(1)));
    opened.send(eventMessage(goal(2), 1));
    opened.send(eventMessage(goal(2), 1));
    opened.send(eventMessage(carry(3), 1));
    opened.send(eventMessage(matchEvent(4, { type: "PERIOD_END", minute: 45, second: 0 }), 1));
    opened.send(eventMessage(matchEvent(5, { type: "PERIOD_END", minute: 45, second: 0, team: "AWAY" }), 1));
    opened.send(eventMessage(pass(6, { period: 2, minute: 45, second: 9 }), 1));

    await waitFor(() => expect(screen.getByRole("timer").textContent).toBe("45:09 2º tempo"));
    expect(announced()).toEqual(["Gol de Lia Duarte (Aurora). 1º tempo, 00:02", "Fim do 1º tempo. 1º tempo, 45:00"]);
    expect(silenced(screen.getByRole("log", { name: "Momentos principais" }))).toBe(false);
    expect(timeline()).toHaveLength(2);
    expect(status("Placar")).toBe("Aurora 1 x 0 Boreal");
  });

  it("shows on the pitch the event of largest index, a pass included, and never announces it", async () => {
    const opened = await openedStream();
    live().answer(scoreboardAt(3), { index: 3, home: 1, away: 0 });
    const before = onThePitch();

    opened.send(eventMessage(goal(1), 1));
    opened.send(eventMessage(pass(3), 1));
    await waitFor(() => expect(onThePitch()).toBe("Passe de Nina Prado (Aurora), no meio-campo, pelo centro"));
    opened.send(eventMessage(shot(2), 1));
    opened.send(eventMessage(goal(1), 1));
    opened.send({ type: "STATE", state: "PAUSED" });

    expect(await screen.findByText("Pausado")).toBeDefined();
    expect(before).toBe("Nenhum evento ainda.");
    expect(onThePitch()).toBe("Passe de Nina Prado (Aurora), no meio-campo, pelo centro");
    expect(announced()).toEqual([
      "Gol de Lia Duarte (Aurora). 1º tempo, 00:01",
      "Chute de Lia Duarte (Aurora), defendido. 1º tempo, 00:02",
    ]);
  });

  it("shows what was played before without announcing it, page by page", async () => {
    answerReplay();
    live().answer(historyFrom(1), { items: [goal(1)], next: 2 });
    live().answer(historyFrom(2), { items: [shot(2), pass(3)] });

    openReplay();
    const opened = await stream();
    opened.send(snapshot(1));
    opened.send(eventMessage(goal(2), 1));
    opened.send(eventMessage(shot(4, { outcome: "POST" }, { team: "AWAY" }), 1));

    await waitFor(() => expect(announced()).toEqual(["Chute de Lia Duarte (Boreal), na trave. 1º tempo, 00:04"]));
    expect(opened.after).toBe(3);
    expect(timeline()).toHaveLength(3);
  });

  it("shows the penalty shootout apart from the Scoreboard, once it exists", async () => {
    const opened = await openedStream();
    const before = screen.queryByRole("status", { name: "Disputa de Pênaltis" });

    opened.send(eventMessage(goal(1, { period: 5, minute: 120 }), 3, 3, { home: 1, away: 0 }));

    await waitFor(() => expect(status("Disputa de Pênaltis")).toBe("Aurora 1 x 0 Boreal"));
    expect(screen.getByText("Disputa de Pênaltis:")).toBeDefined();
    expect(before).toBeNull();
    expect(status("Placar")).toBe("Aurora 3 x 3 Boreal");
    expect(timeline()).toEqual(["Pênalti convertido por Lia Duarte (Aurora)Disputa de Pênaltis"]);
  });

  it("keeps the clock at the furthest point when an earlier time comes after it", async () => {
    const opened = await openedStream();

    opened.send(eventMessage(pass(1, { minute: 10, second: 30 })));
    opened.send(eventMessage(shot(2, {}, { minute: 10, second: 29 })));

    await waitFor(() => expect(timeline()).toHaveLength(1));
    expect(screen.getByRole("timer").textContent).toBe("10:30 1º tempo");
  });

  it("goes on taking events after the Replay completes", async () => {
    const opened = await openedStream();

    opened.send({ type: "STATE", state: "COMPLETED" });
    opened.send(eventMessage(goal(1), 1));

    await waitFor(() => expect(status("Placar")).toBe("Aurora 1 x 0 Boreal"));
    expect(screen.getByText("Concluído")).toBeDefined();
    expect(opened.closed).toBe(false);
  });

  it.each([
    ["PAUSED", "Pausado"],
    ["ENDED", "Encerrado"],
  ])("says that a Replay %s is %s", async (state, label) => {
    const opened = await openedStream();

    opened.send({ type: "STATE", state });

    expect(await screen.findByText(label)).toBeDefined();
  });
});

describe("ReplayScreen, on a late event", () => {
  it("puts it in its place", async () => {
    const opened = await openedStream();
    live().answer(scoreboardAt(3), { index: 3, home: 1, away: 1 });

    opened.send(eventMessage(pass(1)));
    opened.send(eventMessage(goal(3, { team: "AWAY" }), 0, 1));
    opened.send(eventMessage(goal(2), 1, 0));

    await waitFor(() => expect(status("Placar")).toBe("Aurora 1 x 1 Boreal"));
    expect(timeline()).toEqual([
      "Gol de Lia Duarte (Boreal)1º tempo, 00:03",
      "Gol de Lia Duarte (Aurora)1º tempo, 00:02",
    ]);
  });

  it("corrects a Scoreboard that no message ever counted right", async () => {
    const opened = await openedStream();
    live().answer(scoreboardAt(3), { index: 3, home: 2, away: 0 });

    opened.send(eventMessage(goal(1), 1));
    opened.send(eventMessage(pass(3), 1));
    opened.send(eventMessage(goal(2), 1));

    await waitFor(() => expect(status("Placar")).toBe("Aurora 2 x 0 Boreal"));
  });

  it("reads the Scoreboard no more once it is answered", async () => {
    const opened = await openedStream();
    live().answer(scoreboardAt(3), { index: 3, home: 2, away: 0 });
    opened.send(eventMessage(goal(1), 1));
    opened.send(eventMessage(pass(3), 1));
    opened.send(eventMessage(goal(2), 1));
    await waitFor(() => expect(status("Placar")).toBe("Aurora 2 x 0 Boreal"));

    live().answer(scoreboardAt(3), { index: 3, home: 3, away: 0 });
    opened.drop();
    (await waitBeforeReconnecting(1000, 2)).send(snapshot(2));

    await waitFor(() => expect(status("Conexão")).toBe(""));
    expect(status("Placar")).toBe("Aurora 2 x 0 Boreal");
  });

  it("keeps the goals of the messages when an older answer comes after them, and adds the ones only it counts", async () => {
    const opened = await openedStream();
    live().hang(scoreboardAt(4));
    opened.send(eventMessage(pass(4)));
    opened.send(eventMessage(goal(2), 1));
    await waitFor(() => expect(live().hanging).toBe(1));
    opened.send(eventMessage(goal(5), 2));
    await waitFor(() => expect(status("Placar")).toBe("Aurora 2 x 0 Boreal"));

    live().release(scoreboardAt(4), { index: 4, home: 1, away: 1 });

    await waitFor(() => expect(status("Placar")).toBe("Aurora 2 x 1 Boreal"));
  });

  it("asks again, after a delay, until it is answered, even across a reconnection", async () => {
    const opened = await openedStream();
    live().fail(scoreboardAt(3), 503, "common.dependency-unavailable");
    opened.send(eventMessage(pass(3)));
    opened.send(eventMessage(goal(2)));
    await waitFor(() => expect(timer.pending).toBe(1));

    opened.drop();
    await waitFor(() => expect(timer.pending).toBe(2));
    live().answer(scoreboardAt(3), { index: 3, home: 1, away: 0 });
    act(() => timer.advance(1000));

    await waitFor(() => expect(status("Placar")).toBe("Aurora 1 x 0 Boreal"));
    expect((await stream(2)).after).toBe(0);
    expect(timer.pending).toBe(0);
  });

  it("reads once more when another one comes while it reads", async () => {
    const opened = await openedStream();
    live().hang(scoreboardAt(5));
    opened.send(eventMessage(pass(5)));
    opened.send(eventMessage(goal(2)));
    await waitFor(() => expect(live().hanging).toBe(1));
    live().answer(scoreboardAt(6), { index: 6, home: 2, away: 0 });

    opened.send(eventMessage(pass(6)));
    opened.send(eventMessage(goal(3)));
    opened.send(eventMessage(goal(4)));
    await waitFor(() => expect(timeline()).toHaveLength(3));
    live().release(scoreboardAt(5), { index: 5, home: 1, away: 0 });

    await waitFor(() => expect(status("Placar")).toBe("Aurora 2 x 0 Boreal"));
  });
});

describe("ReplayScreen, on the players of the Match", () => {
  const FILE = { versions: { events: 1, freezeFrames: 1 } };

  it("says they are never shown once the Replay is read, before its events, and keeps saying it", async () => {
    answerReplay({ overrides: { ...FILE, hasFreezeFrames: false } });
    live().hang(historyFrom(1));
    openReplay();
    const region = screen.getByRole("status", { name: PITCH_NOTICE });
    const before = region.textContent;

    await waitFor(() => expect(region.textContent).toBe(PLAYERS_NEVER_SHOWN));
    const pitchThen = onThePitch();
    await waitFor(() => expect(live().hanging).toBe(1));
    live().release(historyFrom(1), { items: [pass(1), pass(2)] });
    (await stream()).send(snapshot());
    await waitFor(() => expect(status("Placar")).toBe("Aurora 0 x 0 Boreal"));
    const atTheLivePoint = status(PITCH_NOTICE);
    live().answer(scoreboardAt(1), { index: 1, home: 0, away: 0 });
    fireEvent.click(screen.getByRole("button", { name: "Evento anterior" }));
    await waitFor(() => expect(status("Ponto exibido")).toBe("No passado"));

    expect(before).toBe("");
    expect(silenced(region)).toBe(false);
    expect(pitchThen).toBe("Nenhum evento ainda.");
    expect([atTheLivePoint, status(PITCH_NOTICE)]).toEqual([PLAYERS_NEVER_SHOWN, PLAYERS_NEVER_SHOWN]);
    expect(screen.getByRole("status", { name: PITCH_NOTICE })).toBe(region);
  });

  it("keeps saying so once the Replay obeys a command", async () => {
    const replay = { ...FILE, hasFreezeFrames: false };
    answerReplay({ items: [pass(1)], overrides: replay });
    live().answer(`POST /replays/${REPLAY_ID}/pause`, replayBody(MATCH, { ...replay, state: "PAUSED" }));
    openReplay();
    (await stream()).send(snapshot());
    await waitFor(() => expect(screen.getByText("Em reprodução")).toBeDefined());

    fireEvent.click(screen.getByRole("button", { name: "Pausar" }));

    await waitFor(() => expect(screen.getByText("Pausado")).toBeDefined());
    expect(status(PITCH_NOTICE)).toBe(PLAYERS_NEVER_SHOWN);
  });

  it.each([
    ["only some events lack them", { ...FILE, hasFreezeFrames: true }],
    ["live does not know", FILE],
    ["the Match has no freeze frames", { versions: { events: 1 }, hasFreezeFrames: false }],
  ])("says nothing when %s", async (_case, overrides) => {
    answerReplay({ items: [pass(1)], overrides });
    openReplay();

    (await stream()).send(snapshot());

    await waitFor(() => expect(status("Placar")).toBe("Aurora 0 x 0 Boreal"));
    expect(onThePitch()).toBe("Passe de Nina Prado (Aurora), no meio-campo, pelo centro");
    expect(status(PITCH_NOTICE)).toBe("");
  });
});

describe("ReplayScreen, when events are missing", () => {
  it("warns how many, follows the number, and stops once none is", async () => {
    const opened = await openedStream();
    const region = screen.getByRole("status", { name: GAP });
    const before = region.textContent;

    opened.send(gapMessage(2));
    await waitFor(() => expect(region.textContent).toBe(TWO_MISSING));
    opened.send(gapMessage(1));
    await waitFor(() => expect(region.textContent).toBe(ONE_MISSING));
    opened.send(gapMessage(0));

    await waitFor(() => expect(region.textContent).toBe(""));
    expect(before).toBe("");
    expect(silenced(region)).toBe(false);
    expect(screen.getByRole("status", { name: GAP })).toBe(region);
  });

  it("has the empty live region before anything is known, and warns from the snapshot on", async () => {
    answerReplay();
    openReplay();
    const opened = await stream();
    const region = screen.getByRole("status", { name: GAP });
    const before = region.textContent;

    opened.send(snapshot(1, 0, "PAUSED", 2));

    await waitFor(() => expect(region.textContent).toBe(TWO_MISSING));
    expect(before).toBe("");
    expect(screen.getByRole("status", { name: GAP })).toBe(region);
  });

  it("does not touch the warning, so as not to announce it again, while the number is the same", async () => {
    const opened = await openedStream();
    opened.send(gapMessage(1));
    await waitFor(() => expect(status(GAP)).toBe(ONE_MISSING));
    const region = screen.getByRole("status", { name: GAP });
    const changes: MutationRecord[] = [];
    const observer = new MutationObserver((records) => changes.push(...records));
    observer.observe(region, {
      attributes: true,
      characterData: true,
      childList: true,
      subtree: true,
    });

    opened.send(eventMessage(goal(1), 1));
    opened.send(gapMessage(1));
    opened.send({ type: "STATE", state: "PAUSED" });

    expect(await screen.findByText("Pausado")).toBeDefined();
    changes.push(...observer.takeRecords());
    observer.disconnect();
    expect(changes).toHaveLength(0);
    expect(screen.getByRole("status", { name: GAP })).toBe(region);
    expect(status(GAP)).toBe(ONE_MISSING);
  });

  it("corrects the Scoreboard and the timeline with the late goal, and removes the warning", async () => {
    const opened = await openedStream();
    live().answer(scoreboardAt(3), { index: 3, home: 2, away: 0 });
    opened.send(eventMessage(pass(1)));
    opened.send(eventMessage(goal(3), 1));
    opened.send(gapMessage(1));
    await waitFor(() => expect(status(GAP)).toBe(ONE_MISSING));
    const shown = [status("Placar"), timeline().length];

    opened.send(eventMessage(goal(2), 1));
    opened.send(gapMessage(0));

    await waitFor(() => expect(status(GAP)).toBe(""));
    await waitFor(() => expect(status("Placar")).toBe("Aurora 2 x 0 Boreal"));
    expect(shown).toEqual(["Aurora 1 x 0 Boreal", 1]);
    expect(timeline()).toEqual([
      "Gol de Lia Duarte (Aurora)1º tempo, 00:03",
      "Gol de Lia Duarte (Aurora)1º tempo, 00:02",
    ]);
  });

  it.each([
    ["live", "Ao vivo", 4],
    ["past", "No passado", 3],
  ])("keeps the warning at the %s point until the Scoreboard counts the late goal", async (_point, shown, index) => {
    const opened = await openedStream();
    for (const published of [1, 3, 4]) opened.send(eventMessage(pass(published)));
    opened.send(gapMessage(1));
    await waitFor(() => expect(status(GAP)).toBe(ONE_MISSING));
    live().answer(scoreboardAt(3), { index: 3, home: 0, away: 0 });
    live().answer(scoreboardAt(4), { index: 4, home: 1, away: 0 });
    if (index === 3) fireEvent.click(screen.getByRole("button", { name: "Evento anterior" }));
    await waitFor(() => expect(status("Ponto exibido")).toBe(shown));
    await waitFor(() => expect(status("Placar")).toBe("Aurora 0 x 0 Boreal"));

    live().fail(scoreboardAt(index), 503, "common.dependency-unavailable");
    opened.send(eventMessage(goal(2), index === 3 ? 1 : 0));
    opened.send(gapMessage(0));
    opened.send({ type: "STATE", state: "PAUSED" });
    expect(await screen.findByText("Pausado")).toBeDefined();
    await waitFor(() => expect(timer.pending).toBe(1));
    const meanwhile = [status("Placar"), status(GAP), status("Ponto exibido")];
    live().answer(scoreboardAt(index), { index, home: 1, away: 0 });
    act(() => timer.advance(1000));

    await waitFor(() => expect(status(GAP)).toBe(""));
    expect(meanwhile).toEqual(["Aurora 0 x 0 Boreal", ONE_MISSING, shown]);
    expect(status("Placar")).toBe("Aurora 1 x 0 Boreal");
  });

  it("warns at a past point too, until the late event corrects it", async () => {
    const opened = await openedStream();
    for (const index of [1, 3, 4]) opened.send(eventMessage(pass(index)));
    opened.send(gapMessage(1));
    await waitFor(() => expect(status(GAP)).toBe(ONE_MISSING));
    live().answer(scoreboardAt(3), { index: 3, home: 0, away: 0 });
    live().answer(scoreboardAt(4), { index: 4, home: 1, away: 0 });
    fireEvent.click(screen.getByRole("button", { name: "Evento anterior" }));
    await waitFor(() => expect(status("Placar")).toBe("Aurora 0 x 0 Boreal"));
    const past = [status("Ponto exibido"), status(GAP)];

    live().answer(scoreboardAt(3), { index: 3, home: 1, away: 0 });
    opened.send(eventMessage(goal(2), 1));
    opened.send(gapMessage(0));

    await waitFor(() => expect(status(GAP)).toBe(""));
    await waitFor(() => expect(status("Placar")).toBe("Aurora 1 x 0 Boreal"));
    expect(past).toEqual(["No passado", ONE_MISSING]);
    expect(status("Ponto exibido")).toBe("No passado");
    expect(timeline()).toEqual(["Gol de Lia Duarte (Aurora)1º tempo, 00:02"]);
  });

  it("takes a larger number from the snapshot of a reconnection at once, and a smaller one only from the gap after it", async () => {
    const opened = await openedStream();
    opened.send(gapMessage(1));
    await waitFor(() => expect(status(GAP)).toBe(ONE_MISSING));
    opened.drop();
    await waitFor(() => expect(status("Conexão")).toBe("Reconectando…"));
    const disconnected = status(GAP);

    const again = await waitBeforeReconnecting(1000, 2);
    again.send(snapshot(0, 0, "PLAYING", 2));
    await waitFor(() => expect(status(GAP)).toBe(TWO_MISSING));
    again.drop();
    const last = await waitBeforeReconnecting(1000, 3);
    last.send(snapshot());
    await waitFor(() => expect(status("Conexão")).toBe(""));
    const beforeTheGap = status(GAP);
    last.send(gapMessage(0));

    await waitFor(() => expect(status(GAP)).toBe(""));
    expect([disconnected, beforeTheGap]).toEqual([ONE_MISSING, TWO_MISSING]);
  });

  describe.each([
    { point: "live", rewinds: 0, index: 4 },
    { point: "past", rewinds: 1, index: 3 },
  ])("at the $point point, when the late goal was stored while it reconnected", ({ rewinds, index }) => {
    const resumption = [snapshot(1), eventMessage(goal(2), 1), eventMessage(pass(3), 1), eventMessage(pass(4), 1)];

    it.each([1, 2, 3, 4])("keeps the warning if the connection drops again after %i messages", async (received) => {
      const opened = await openedStream();
      for (const published of [1, 3, 4]) opened.send(eventMessage(pass(published)));
      opened.send(gapMessage(1));
      await waitFor(() => expect(status(GAP)).toBe(ONE_MISSING));
      live().answer(scoreboardAt(3), { index: 3, home: 0, away: 0 });
      for (let step = 0; step < rewinds; step += 1) {
        fireEvent.click(screen.getByRole("button", { name: "Evento anterior" }));
      }
      await waitFor(() => expect(status("Placar")).toBe("Aurora 0 x 0 Boreal"));
      for (const read of [3, 4]) live().fail(scoreboardAt(read), 503, "common.dependency-unavailable");
      opened.drop();

      const again = await waitBeforeReconnecting(1000, 2);
      for (const message of resumption.slice(0, received)) again.send(message);
      again.close(1013);
      await waitFor(() => expect(status("Conexão")).toBe("Reconectando…"));
      const rereads = received === 1 ? 0 : 1 + rewinds;
      await waitFor(() => expect(timer.pending).toBe(1 + rereads));
      const cut = status(GAP);
      for (const read of [3, 4]) live().answer(scoreboardAt(read), { index: read, home: 1, away: 0 });
      act(() => timer.advance(10_000));
      const last = await stream(3);
      for (const message of [...resumption, gapMessage(0)]) last.send(message);

      await waitFor(() => expect(status(GAP)).toBe(""));
      expect(cut).toBe(ONE_MISSING);
      expect(status("Placar")).toBe("Aurora 1 x 0 Boreal");
      expect(timeline()).toEqual(["Gol de Lia Duarte (Aurora)1º tempo, 00:02"]);
      expect(screen.getByRole<HTMLInputElement>("slider").value).toBe(String(index));
    });
  });

  it("keeps the warning when the Replay expires, since nothing will correct what it shows", async () => {
    const opened = await openedStream();
    opened.send(gapMessage(1));
    await waitFor(() => expect(status(GAP)).toBe(ONE_MISSING));

    opened.close(1000);

    expect((await screen.findByRole("alert")).textContent).toContain(NOT_FOUND);
    expect(status(GAP)).toBe(ONE_MISSING);
  });
});

describe("ReplayScreen, when the connection drops", () => {
  it("connects again after the largest index without a gap, and announces what it missed and nothing twice", async () => {
    const opened = await openedStream();
    opened.send(eventMessage(goal(1), 1));
    opened.send(eventMessage(pass(2), 1));
    opened.send(eventMessage(shot(4), 1));
    await waitFor(() => expect(timeline()).toHaveLength(2));

    opened.drop();
    await waitFor(() => expect(status("Conexão")).toBe("Reconectando…"));
    const shown = [status("Placar"), timeline().length];
    live().answer(historyFrom(1), { items: [goal(1), pass(2), shot(4), goal(5, { team: "AWAY" })] });
    const again = await waitBeforeReconnecting(1000, 2);
    again.send(snapshot(1));
    again.send(eventMessage(shot(4), 1));
    again.send(eventMessage(goal(5, { team: "AWAY" }), 1, 1));

    await waitFor(() => expect(status("Placar")).toBe("Aurora 1 x 1 Boreal"));
    expect(shown).toEqual(["Aurora 1 x 0 Boreal", 2]);
    expect(again.after).toBe(2);
    expect(status("Conexão")).toBe("");
    expect(announced()).toEqual([
      "Gol de Lia Duarte (Aurora). 1º tempo, 00:01",
      "Chute de Lia Duarte (Aurora), defendido. 1º tempo, 00:04",
      "Gol de Lia Duarte (Boreal). 1º tempo, 00:05",
    ]);
  });

  it("waits longer after each failure, up to 10 seconds, and 1 second again after a snapshot", async () => {
    answerReplay();
    openReplay();
    (await stream()).close(1011);
    let connections = 1;
    for (const delay of [1000, 2000, 5000, 10_000, 10_000]) {
      connections += 1;
      (await waitBeforeReconnecting(delay, connections)).close(1013);
    }
    const opened = await waitBeforeReconnecting(10_000, 7);
    opened.send(snapshot());
    await waitFor(() => expect(status("Conexão")).toBe(""));

    opened.close(1001);

    expect((await waitBeforeReconnecting(1000, 8)).closed).toBe(false);
  });

  it("goes on from the page of the history it had reached", async () => {
    answerReplay();
    live().answer(historyFrom(1), { items: [goal(1)], next: 2 });
    live().fail(historyFrom(2), 503, "common.dependency-unavailable");
    openReplay();
    await waitFor(() => expect(timer.pending).toBe(1));
    const shown = timeline().length;

    live().answer(historyFrom(2), { items: [pass(2)] });
    const opened = await waitBeforeReconnecting(1000, 1);

    expect(shown).toBe(1);
    expect(opened.after).toBe(2);
  });

  it("recovers when live comes back", async () => {
    live().fail(`GET /replays/${REPLAY_ID}`, 503, "common.dependency-unavailable");
    openReplay();
    await waitFor(() => expect(status("Conexão")).toBe("Reconectando…"));
    const alert = screen.queryByRole("alert");

    answerReplay();
    (await waitBeforeReconnecting(1000, 1)).send(snapshot(2, 1));

    await waitFor(() => expect(status("Placar")).toBe("Aurora 2 x 1 Boreal"));
    expect(alert).toBeNull();
  });
});

describe("ReplayScreen, when the Replay cannot go on", () => {
  it.each([
    [1000, NOT_FOUND],
    [1008, "Algo deu errado do nosso lado. Tente novamente em instantes."],
  ])("stops on the close code %i, keeping what it showed", async (code, message) => {
    const opened = await openedStream();
    opened.send(eventMessage(goal(1), 1));
    await waitFor(() => expect(timeline()).toHaveLength(1));

    opened.close(code);

    expect((await screen.findByRole("alert")).textContent).toContain(message);
    expect(status("Placar")).toBe("Aurora 1 x 0 Boreal");
    expect(timeline()).toHaveLength(1);
    expect(status("Conexão")).toBe("");
    expect(timer.pending).toBe(0);
  });

  it("stops when the Scoreboard it reads again is of a Replay not found", async () => {
    const opened = await openedStream();
    live().fail(scoreboardAt(3), 404, "live.replay-not-found");

    opened.send(eventMessage(pass(3)));
    opened.send(eventMessage(goal(2), 1));

    expect((await screen.findByRole("alert")).textContent).toContain(NOT_FOUND);
    await waitFor(() => expect(opened.closed).toBe(true));
    expect(timer.pending).toBe(0);
  });

  it("stops asking for the Scoreboard as well", async () => {
    const opened = await openedStream();
    live().fail(scoreboardAt(3), 503, "common.dependency-unavailable");
    opened.send(eventMessage(pass(3)));
    opened.send(eventMessage(goal(2)));
    await waitFor(() => expect(timer.pending).toBe(1));

    opened.close(1000);

    await screen.findByRole("alert");
    expect(timer.pending).toBe(0);
  });

  it.each([
    ["that does not exist", () => live().fail(`GET /replays/${REPLAY_ID}`, 404, "live.replay-not-found")],
    [
      "that expires before its history is read",
      () => {
        answerReplay();
        live().fail(historyFrom(1), 404, "live.replay-not-found");
      },
    ],
    ["of another Match", () => live().answer(`GET /replays/${REPLAY_ID}`, replayBody(OTHER_MATCH))],
  ])("does not find a Replay %s", async (_which, answer) => {
    answer();

    openReplay();

    expect((await screen.findByRole("alert")).textContent).toContain(NOT_FOUND);
    expect(live().streams).toEqual([]);
    expect(timer.pending).toBe(0);
  });

  it.each(["", "not-an-id", `${REPLAY_ID}/events`])("does not ask live for the fragment %j", (hash) => {
    openReplay(hash);

    expect(screen.getByRole("alert").textContent).toContain(NOT_FOUND);
  });
});

describe("ReplayScreen, once left", () => {
  it("closes the socket and leaves nothing pending", async () => {
    const opened = await openedStream();

    cleanup();

    await waitFor(() => expect(opened.closed).toBe(true));
    expect(timer.pending).toBe(0);
    expect(live().streams).toHaveLength(1);
  });

  it("ends the wait to reconnect", async () => {
    const opened = await openedStream();
    opened.drop();
    await waitFor(() => expect(timer.pending).toBe(1));

    cleanup();

    expect(timer.pending).toBe(0);
  });

  it("drops the request under way", async () => {
    live().hang(`GET /replays/${REPLAY_ID}`);
    openReplay();
    await waitFor(() => expect(live().hanging).toBe(1));

    cleanup();

    await waitFor(() => expect(live().hanging).toBe(0));
    expect(timer.pending).toBe(0);
  });

  it("shows only the new Replay when the fragment changes", async () => {
    const opened = await openedStream();
    opened.send(eventMessage(goal(1), 1));
    await waitFor(() => expect(timeline()).toHaveLength(1));
    answerReplay({ replay: OTHER_REPLAY });

    window.location.hash = OTHER_REPLAY;
    opened.send(eventMessage(goal(2), 2));
    const other = await stream(2);
    other.send(snapshot(0, 1));

    await waitFor(() => expect(status("Placar")).toBe("Aurora 0 x 1 Boreal"));
    await waitFor(() => expect(opened.closed).toBe(true));
    expect(other.replay).toBe(OTHER_REPLAY);
    expect(timeline()).toEqual([]);
    expect(announced()).toEqual([]);
  });
});

describe("ReplayScreen, on a message that breaks the contract", () => {
  it.each([
    ["that is not JSON", "{"],
    ["that is binary", new TextEncoder().encode(JSON.stringify(eventMessage(goal(1), 1)))],
    ["of an unknown type", JSON.stringify({ type: "REWIND" })],
    ["with a gap below zero", JSON.stringify(gapMessage(-1))],
    ["with a gap of no number", JSON.stringify({ type: "GAP" })],
    ["with an event that breaks it", JSON.stringify(eventMessage({ ...goal(1), xg: 0.4 }, 1))],
  ])("skips one %s and goes on", async (_which, data) => {
    const errors = captureConsoleErrors();
    const opened = await openedStream();

    opened.sendRaw(data);
    opened.send(eventMessage(shot(2)));

    await waitFor(() => expect(timeline()).toEqual(["Chute de Lia Duarte (Aurora), defendido1º tempo, 00:02"]));
    expect(status("Placar")).toBe("Aurora 0 x 0 Boreal");
    expect(status(GAP)).toBe("");
    expect(screen.queryByRole("alert")).toBeNull();
    expect(errors()).toEqual(["an answer of live breaks the contract"]);
  });

  it("does not take a snapshot that does not tell how many events are missing", async () => {
    const errors = captureConsoleErrors();
    answerReplay();
    openReplay();
    const opened = await stream();

    opened.sendRaw(JSON.stringify({ type: "SNAPSHOT", state: "PAUSED", scoreboard: { home: 2, away: 0 } }));
    opened.send(eventMessage(shot(1)));

    await waitFor(() => expect(timeline()).toHaveLength(1));
    expect(status("Placar")).toBe("Aurora 0 x 0 Boreal");
    expect(status("Conexão")).toBe("Conectando…");
    expect(errors()).toEqual(["an answer of live breaks the contract"]);
  });

  it("tries again when a body breaks it", async () => {
    const errors = captureConsoleErrors();
    live().answerRaw(`GET /replays/${REPLAY_ID}`, 200, JSON.stringify({ id: REPLAY_ID }));
    openReplay();
    await waitFor(() => expect(timer.pending).toBe(1));

    answerReplay();
    act(() => timer.advance(1000));

    expect((await stream()).after).toBe(0);
    expect(errors()).toEqual(["an answer of live breaks the contract"]);
  });
});
