// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { FakeTimer } from "../../testing/fake-timer";
import { goal, matchEvent, pass, REPLAY_ID, replayBody, shot } from "../../testing/live-fixtures";
import { useLiveServer } from "../../testing/live-page-server";
import type { LiveStream } from "../../testing/live-server";
import {
  announced,
  eventMessage,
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

const REPLAY = `GET /replays/${REPLAY_ID}`;
const PAUSE = `POST /replays/${REPLAY_ID}/pause`;
const END = `POST /replays/${REPLAY_ID}/end`;
const SPEED = `POST /replays/${REPLAY_ID}/speed`;
const UNAVAILABLE = "Um serviço de que dependemos está fora do ar. Tente novamente em instantes.";
const COMMANDS = ["Pausar", "1x", "2x", "5x", "10x", "30x", "Encerrar"];
const NINA = "Passe de Nina Prado (Aurora), no meio-campo, pelo centro";
const START = matchEvent(1, { type: "PERIOD_START", second: 0 });
const PASS = pass(2, { minute: 10, second: 0 });
const GOAL = goal(3, { minute: 23, second: 5 });
const PASS_AFTER = pass(4, { minute: 24, second: 15 });
const PLAYED = [START, PASS, GOAL, PASS_AFTER];

const live = useLiveServer();
let timer: FakeTimer;

beforeEach(() => {
  timer = new FakeTimer();
});

afterEach(() => {
  window.location.hash = "";
});

function openScreen(): void {
  window.location.hash = REPLAY_ID;
  render(<ReplayScreen liveUrl={live().baseUrl} match={MATCH} homeTeam="Aurora" awayTeam="Boreal" timer={timer} />);
}

async function stream(count = 1): Promise<LiveStream> {
  await waitFor(() => expect(live().streams).toHaveLength(count));
  const latest = live().streams.at(-1);
  if (latest === undefined) throw new Error("no stream");
  return latest;
}

async function watching(overrides: Readonly<Record<string, unknown>> = {}): Promise<LiveStream> {
  const replay = replayBody(MATCH, overrides);
  live().host(replay);
  live().answer(historyFrom(1), { items: [] });
  openScreen();
  const opened = await stream();
  opened.send(snapshot(0, 0, String(replay["state"])));
  await waitFor(() => expect(status("Conexão")).toBe(""));
  return opened;
}

async function watchingPlayed(): Promise<LiveStream> {
  const opened = await watching();
  opened.send(eventMessage(START));
  opened.send(eventMessage(PASS));
  opened.send(eventMessage(GOAL, 1));
  opened.send(eventMessage(PASS_AFTER, 1));
  await waitFor(() => expect(slider().max).toBe("4"));
  return opened;
}

function button(name: string): HTMLButtonElement {
  return screen.getByRole<HTMLButtonElement>("button", { name });
}

function click(name: string): void {
  fireEvent.click(button(name));
}

function order(name: string): void {
  click(name);
  if (name === "Encerrar") click("Encerrar Replay");
}

function confirmation(): HTMLElement | null {
  return screen.queryByRole("alertdialog", {
    name: "Encerrar o Replay?",
    description: "O Replay termina e não pode ser retomado.",
  });
}

function askToEnd(): void {
  click("Encerrar");
  expect(confirmation()).not.toBeNull();
}

function statusBehind(name: string): string | null {
  return screen.getByRole("status", { name, hidden: true }).textContent;
}

async function closedOnTheTrigger(): Promise<void> {
  await waitFor(() => expect(confirmation()).toBeNull());
  await waitFor(() => expect(document.activeElement).toBe(button("Encerrar")));
}

function available(name: string): boolean {
  return button(name).getAttribute("aria-disabled") === "false";
}

function slider(): HTMLInputElement {
  return screen.getByRole<HTMLInputElement>("slider", { name: "Ponto da Partida" });
}

function goTo(index: number): void {
  fireEvent.change(slider(), { target: { value: String(index) } });
}

function clock(): string | null {
  return screen.getByRole("timer", { name: "Relógio" }).textContent;
}

function chosenSpeeds(): (string | null)[] {
  return within(screen.getByRole("group", { name: "Velocidade" }))
    .queryAllByRole("button", { pressed: true })
    .map(({ textContent }) => textContent);
}

async function rewound(index: number, home = 0, away = 0): Promise<void> {
  live().answer(scoreboardAt(index), { index, home, away });
  goTo(index);
  await waitFor(() => expect(status("Placar")).toBe(`Aurora ${home} x ${away} Boreal`));
  expect(status("Ponto exibido")).toBe("No passado");
}

async function reconnecting(opened: LiveStream): Promise<void> {
  opened.drop();
  await waitFor(() => expect(status("Conexão")).toBe("Reconectando…"));
  await waitFor(() => expect(timer.pending).toBe(1));
}

describe("ReplayScreen, to command the Replay", () => {
  it("has every control in its place, unavailable, before anything is known", () => {
    openScreen();

    expect(COMMANDS.filter(available)).toEqual([]);
    expect(["Evento anterior", "Próximo evento", "Voltar ao vivo"].filter(available)).toEqual([]);
    expect(chosenSpeeds()).toEqual([]);
    expect(slider().disabled).toBe(true);
    expect(status("Ponto exibido")).toBe("");
  });

  it("pauses and resumes with the same button", async () => {
    await watching();
    const toggle = button("Pausar");

    fireEvent.click(toggle);
    expect(await screen.findByText("Pausado")).toBeDefined();
    const paused = [live().hosted(REPLAY_ID).state, toggle.textContent];
    await waitFor(() => expect(available("Retomar")).toBe(true));
    fireEvent.click(toggle);

    expect(await screen.findByText("Em reprodução")).toBeDefined();
    expect(paused).toEqual(["PAUSED", "Retomar"]);
    expect(live().hosted(REPLAY_ID).state).toBe("PLAYING");
    expect(button("Pausar")).toBe(toggle);
  });

  it.each([1, 2, 5, 10, 30])("plays at %ix", async (speed) => {
    const before = speed === 1 ? 2 : 1;
    await watching({ speed: before });
    const chosenBefore = chosenSpeeds();

    click(`${speed}x`);

    await waitFor(() => expect(chosenSpeeds()).toEqual([`${speed}x`]));
    expect(chosenBefore).toEqual([`${before}x`]);
    expect(live().hosted(REPLAY_ID).speed).toBe(speed);
  });

  it("ends the Replay for good", async () => {
    const opened = await watchingPlayed();

    order("Encerrar");
    expect(await screen.findByText("Encerrado")).toBeDefined();
    opened.send({ type: "STATE", state: "PLAYING" });
    opened.send(eventMessage(pass(5), 1));

    await waitFor(() => expect(slider().max).toBe("5"));
    expect(live().hosted(REPLAY_ID).state).toBe("ENDED");
    expect(screen.getByText("Encerrado")).toBeDefined();
    expect(COMMANDS.filter(available)).toEqual([]);
    expect(status("Ponto exibido")).toBe("No fim");
  });

  it("shows the state and the speed of the answer, not those asked for", async () => {
    await watching();
    live().answer(SPEED, replayBody(MATCH, { state: "PAUSED", speed: 5 }));

    click("30x");

    await waitFor(() => expect(chosenSpeeds()).toEqual(["5x"]));
    expect(screen.getByText("Pausado")).toBeDefined();
  });

  it("changes nothing until the answer", async () => {
    await watching();
    live().hang(PAUSE);

    click("Pausar");
    await waitFor(() => expect(live().hanging).toBe(1));

    expect(screen.getByText("Em reprodução")).toBeDefined();
    expect(button("Pausar")).toBeDefined();
    expect(COMMANDS.filter(available)).toEqual([]);
  });

  it("reads the speed again when it reconnects", async () => {
    const opened = await watching();
    await reconnecting(opened);
    live().host(replayBody(MATCH, { speed: 10 }));

    act(() => timer.advance(1000));
    await stream(2);

    await waitFor(() => expect(chosenSpeeds()).toEqual(["10x"]));
  });

  it("obeys during a reconnection", async () => {
    await reconnecting(await watching());

    click("10x");

    await waitFor(() => expect(chosenSpeeds()).toEqual(["10x"]));
    expect(status("Conexão")).toBe("Reconectando…");
  });
});

describe("ReplayScreen, asked to end the Replay", () => {
  it("ends it only once confirmed", async () => {
    await watching();

    askToEnd();
    const whileAsked = [live().hosted(REPLAY_ID).state, document.activeElement];
    const cancel = button("Cancelar");
    click("Encerrar Replay");

    expect(await screen.findByText("Encerrado")).toBeDefined();
    expect(whileAsked).toEqual(["PLAYING", cancel]);
    expect(live().hosted(REPLAY_ID).state).toBe("ENDED");
    await closedOnTheTrigger();
  });

  it.each([
    ["cancel", () => click("Cancelar")],
    ["Esc", () => fireEvent.keyDown(document.activeElement ?? document.body, { key: "Escape" })],
  ])("changes nothing on %s", async (_which, giveUp) => {
    await watching();
    askToEnd();

    giveUp();

    await closedOnTheTrigger();
    click("Pausar");
    expect(await screen.findByText("Pausado")).toBeDefined();
    expect(live().hosted(REPLAY_ID).state).toBe("PAUSED");
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("goes on meanwhile, announces each new moment and leaves the focus where it is", async () => {
    const opened = await watchingPlayed();
    askToEnd();
    const chosen = button("Encerrar Replay");
    chosen.focus();
    const before = announced();

    opened.send(eventMessage(goal(5, { minute: 30, second: 0 }), 2));

    await waitFor(() => expect(statusBehind("Placar")).toBe("Aurora 2 x 0 Boreal"));
    expect(announced()).toEqual([...before, "Gol de Lia Duarte (Aurora). 1º tempo, 30:00"]);
    expect(confirmation()).not.toBeNull();
    expect(document.activeElement).toBe(chosen);
  });

  it.each([
    ["it finishes", (opened: LiveStream) => opened.send({ type: "STATE", state: "COMPLETED" }), "Concluído"],
    ["it is ended elsewhere", (opened: LiveStream) => opened.send({ type: "STATE", state: "ENDED" }), "Encerrado"],
    ["it expires", (opened: LiveStream) => opened.close(1000), NOT_FOUND],
  ])("closes by itself, and sends nothing, when %s", async (_which, finish, shown) => {
    const opened = await watching();
    askToEnd();

    finish(opened);

    await closedOnTheTrigger();
    expect(screen.getByText(shown)).toBeDefined();
    expect(available("Encerrar")).toBe(false);
    expect(live().hosted(REPLAY_ID).state).toBe("PLAYING");
  });

  it("closes by itself when the reading after a command that failed says that it is over", async () => {
    await watching();
    live().fail(PAUSE, 503, "common.dependency-unavailable");
    click("Pausar");
    await waitFor(() => expect(timer.pending).toBe(1));
    askToEnd();

    live().host(replayBody(MATCH, { state: "COMPLETED" }));
    act(() => timer.advance(1000));

    await closedOnTheTrigger();
    expect(screen.getByText("Concluído")).toBeDefined();
  });

  it("does not ask while a command waits for its answer, nor by itself after it", async () => {
    await watching();
    live().hang(PAUSE);
    click("Pausar");
    await waitFor(() => expect(live().hanging).toBe(1));

    click("Encerrar");
    const whilePending = confirmation();
    live().release(PAUSE, replayBody(MATCH, { state: "PAUSED" }));
    await waitFor(() => expect(available("Encerrar")).toBe(true));

    expect([whilePending, confirmation()]).toEqual([null, null]);
    askToEnd();
  });

  it("does not ask once it is over", async () => {
    const opened = await watching();
    opened.send({ type: "STATE", state: "COMPLETED" });
    await screen.findByText("Concluído");

    click("Encerrar");

    expect(confirmation()).toBeNull();
  });

  it("sends one command on a double click", async () => {
    await watching();
    live().hang(END);
    askToEnd();
    const confirm = button("Encerrar Replay");

    act(() => {
      confirm.click();
      confirm.click();
    });
    await waitFor(() => expect(live().hanging).toBe(1));
    live().release(END, replayBody(MATCH, { state: "ENDED" }));

    expect(await screen.findByText("Encerrado")).toBeDefined();
    expect(live().hanging).toBe(0);
  });

  it("is confirmed by a pointer only once there was time to read it", async () => {
    await watching();
    askToEnd();
    const confirm = button("Encerrar Replay");

    fireEvent.click(confirm, { detail: 1 });
    fireEvent.click(confirm, { detail: 2 });
    const atOnce = confirmation();
    await waitFor(
      () => {
        fireEvent.click(confirm, { detail: 1 });
        expect(confirmation()).toBeNull();
      },
      { timeout: 5000 },
    );

    expect(atOnce).not.toBeNull();
    expect(await screen.findByText("Encerrado")).toBeDefined();
    expect(live().hosted(REPLAY_ID).state).toBe("ENDED");
  });

  it("stays when the connection drops and still ends it", async () => {
    const opened = await watching();
    askToEnd();

    opened.drop();
    await waitFor(() => expect(statusBehind("Conexão")).toBe("Reconectando…"));
    expect(confirmation()).not.toBeNull();
    click("Encerrar Replay");

    expect(await screen.findByText("Encerrado")).toBeDefined();
    expect(live().hosted(REPLAY_ID).state).toBe("ENDED");
  });

  it("can be asked again after a failure, and closes on the late effect of the first command", async () => {
    const opened = await watching();
    live().fail(END, 503, "common.dependency-unavailable");
    askToEnd();
    click("Encerrar Replay");
    const alert = await within(screen.getByRole("group", { name: "Controles do Replay" })).findByRole("alert");
    expect(alert.textContent).toContain(UNAVAILABLE);
    await waitFor(() => expect(available("Encerrar")).toBe(true));

    askToEnd();
    opened.send({ type: "STATE", state: "ENDED" });

    await closedOnTheTrigger();
    expect(screen.getByText("Encerrado")).toBeDefined();
  });

  it("says that it was already over when confirmed too late", async () => {
    await watching();
    askToEnd();
    live().host(replayBody(MATCH, { state: "COMPLETED" }));

    click("Encerrar Replay");

    const alert = await screen.findByRole("alert");
    expect(alert.textContent).toContain("Esse Replay já terminou. Crie outro para assistir de novo.");
    expect(await screen.findByText("Concluído")).toBeDefined();
    await closedOnTheTrigger();
  });
});

describe("ReplayScreen, when a command fails", () => {
  it("says that the Replay is over, among its controls, and shows its state", async () => {
    await watching();
    live().host(replayBody(MATCH, { state: "COMPLETED" }));

    click("Pausar");

    const alert = await within(screen.getByRole("group", { name: "Controles do Replay" })).findByRole("alert");
    expect(alert.textContent).toContain("Esse Replay já terminou. Crie outro para assistir de novo.");
    expect(await screen.findByText("Concluído")).toBeDefined();
    expect(COMMANDS.filter(available)).toEqual([]);
  });

  it("shows what took effect even so", async () => {
    await watching();
    live().fail(SPEED, 503, "common.dependency-unavailable");
    live().host(replayBody(MATCH, { state: "PAUSED", speed: 30 }));

    click("30x");

    await waitFor(() => expect(chosenSpeeds()).toEqual(["30x"]));
    expect(screen.getByText("Pausado")).toBeDefined();
    expect(screen.getByRole("alert").textContent).toContain(UNAVAILABLE);
    expect(available("Retomar")).toBe(true);
  });

  it("reads the Replay again until it is answered", async () => {
    await watching();
    live().fail(SPEED, 503, "common.dependency-unavailable");
    live().fail(REPLAY, 503, "common.dependency-unavailable");
    click("30x");
    await waitFor(() => expect(timer.pending).toBe(1));
    act(() => timer.advance(1000));
    await waitFor(() => expect(timer.pending).toBe(1));

    live().answer(REPLAY, replayBody(MATCH, { speed: 30 }));
    act(() => timer.advance(2000));

    await waitFor(() => expect(chosenSpeeds()).toEqual(["30x"]));
  });

  it.each([
    ["no other command", []],
    ["Pausar", ["Pausar"]],
    ["the speed it had", ["1x"]],
    ["another speed and Encerrar", ["10x", "Encerrar"]],
  ])("shows a speed that takes effect late, however late, after %s failed too", async (_which, others) => {
    await watching();
    for (const command of [SPEED, PAUSE, END]) live().fail(command, 503, "common.dependency-unavailable");
    for (const name of ["30x", ...others]) {
      await waitFor(() => expect(available(name)).toBe(true));
      order(name);
      await waitFor(() => expect(timer.pending).toBe(1));
    }
    for (const delay of [1000, 2000, 5000, 10_000]) {
      act(() => timer.advance(delay));
      await waitFor(() => expect(timer.pending).toBe(1));
    }
    const before = chosenSpeeds();

    live().host(replayBody(MATCH, { speed: 30 }));
    act(() => timer.advance(10_000));

    await waitFor(() => expect(chosenSpeeds()).toEqual(["30x"]));
    expect(before).toEqual(["1x"]);
  });

  it("reads the Replay no more once a command is answered", async () => {
    await watching();
    live().fail(SPEED, 503, "common.dependency-unavailable");
    click("30x");
    await waitFor(() => expect(timer.pending).toBe(1));

    click("Pausar");

    expect(await screen.findByText("Pausado")).toBeDefined();
    expect(screen.queryByRole("alert")).toBeNull();
    expect(timer.pending).toBe(0);
  });

  it("reads it no more once the Replay is over at another speed", async () => {
    await watching();
    live().fail(SPEED, 503, "common.dependency-unavailable");
    click("30x");
    await waitFor(() => expect(timer.pending).toBe(1));

    live().host(replayBody(MATCH, { state: "COMPLETED" }));
    act(() => timer.advance(1000));

    expect(await screen.findByText("Concluído")).toBeDefined();
    expect(timer.pending).toBe(0);
  });

  it.each([
    ["Pausar", "pause", "PLAYING", "PAUSED", "Pausado"],
    ["Retomar", "resume", "PAUSED", "PLAYING", "Em reprodução"],
    ["Encerrar", "end", "PLAYING", "ENDED", "Encerrado"],
  ])("shows the late effect of %s once the Replay tells it", async (name, command, before, after, label) => {
    const opened = await watching({ state: before });
    live().fail(`POST /replays/${REPLAY_ID}/${command}`, 503, "common.dependency-unavailable");
    order(name);
    await screen.findByRole("alert");
    await waitFor(() => expect(available(name)).toBe(true));

    opened.send({ type: "STATE", state: after });

    expect(await screen.findByText(label)).toBeDefined();
  });

  it("forgets the failure and that reading when the next command starts", async () => {
    await watching();
    live().fail(SPEED, 503, "common.dependency-unavailable");
    live().fail(REPLAY, 503, "common.dependency-unavailable");
    click("30x");
    await waitFor(() => expect(timer.pending).toBe(1));
    const alert = screen.queryByRole("alert");
    live().hang(PAUSE);

    click("Pausar");

    expect(alert).not.toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
    expect(timer.pending).toBe(0);
  });
});

describe("ReplayScreen, when answers and messages cross", () => {
  it("keeps the state told after the command was sent, and takes the speed of its answer", async () => {
    const opened = await watching();
    live().hang(PAUSE);
    click("Pausar");
    await waitFor(() => expect(live().hanging).toBe(1));
    opened.send({ type: "STATE", state: "PAUSED" });
    await screen.findByText("Pausado");
    opened.send({ type: "STATE", state: "PLAYING" });
    await screen.findByText("Em reprodução");

    live().release(PAUSE, replayBody(MATCH, { state: "PAUSED", speed: 5 }));

    await waitFor(() => expect(chosenSpeeds()).toEqual(["5x"]));
    expect(screen.getByText("Em reprodução")).toBeDefined();
  });

  it("sends one command at a time", async () => {
    await watching();
    live().hang(PAUSE);

    act(() => {
      button("Pausar").click();
      button("5x").click();
    });
    await waitFor(() => expect(live().hanging).toBe(1));
    live().release(PAUSE, replayBody(MATCH, { state: "PAUSED" }));

    expect(await screen.findByText("Pausado")).toBeDefined();
    expect(live().hosted(REPLAY_ID).speed).toBe(1);
    expect(chosenSpeeds()).toEqual(["1x"]);
  });

  it("keeps the answer of a command over a reading of the Replay asked before it", async () => {
    const opened = await watching();
    await reconnecting(opened);
    live().hang(REPLAY);
    act(() => timer.advance(1000));
    await waitFor(() => expect(live().hanging).toBe(1));
    live().host(replayBody(MATCH, { speed: 10 }));
    click("Pausar");
    await screen.findByText("Pausado");

    live().release(REPLAY, replayBody(MATCH));
    await stream(2);

    expect(screen.getByText("Pausado")).toBeDefined();
    expect(chosenSpeeds()).toEqual(["10x"]);
  });

  it("keeps the latest reading of the Replay over one asked before it and answered after", async () => {
    const opened = await watching();
    await reconnecting(opened);
    live().fail(SPEED, 503, "common.dependency-unavailable");
    act(() => timer.advance(500));
    click("30x");
    await waitFor(() => expect(timer.pending).toBe(2));
    live().hang(REPLAY);
    act(() => timer.advance(500));
    await waitFor(() => expect(live().hanging).toBe(1));
    live().answer(REPLAY, replayBody(MATCH, { speed: 30 }));
    act(() => timer.advance(500));
    await waitFor(() => expect(chosenSpeeds()).toEqual(["30x"]));

    live().release(REPLAY, replayBody(MATCH));
    await stream(2);

    expect(chosenSpeeds()).toEqual(["30x"]);
  });

  it("keeps the state told after a reading of the Replay was asked, and takes its speed", async () => {
    const opened = await watching();
    live().fail(PAUSE, 503, "common.dependency-unavailable");
    live().hang(REPLAY);
    click("Pausar");
    await waitFor(() => expect(live().hanging).toBe(1));
    opened.send({ type: "STATE", state: "PAUSED" });
    await screen.findByText("Pausado");

    live().release(REPLAY, replayBody(MATCH, { speed: 5 }));

    await waitFor(() => expect(chosenSpeeds()).toEqual(["5x"]));
    expect(screen.getByText("Pausado")).toBeDefined();
  });
});

describe("ReplayScreen, back at a moment already shown", () => {
  it("shows everything of that point, while the Replay goes on, and the current point on return", async () => {
    const opened = await watchingPlayed();
    live().hang(scoreboardAt(2));

    goTo(2);
    await waitFor(() => expect(live().hanging).toBe(1));
    const beforeTheAnswer = status("Placar");
    live().release(scoreboardAt(2), { index: 2, home: 0, away: 0 });

    await waitFor(() => expect(status("Placar")).toBe("Aurora 0 x 0 Boreal"));
    expect(beforeTheAnswer).toBe("Aurora x Boreal");
    expect(clock()).toBe("10:00 1º tempo");
    expect(onThePitch()).toBe(NINA);
    expect(timeline()).toEqual(["Início do 1º tempo1º tempo, 00:00"]);
    expect([slider().value, slider().max, slider().getAttribute("aria-valuetext")]).toEqual([
      "2",
      "4",
      "10:00 1º tempo",
    ]);
    expect(status("Ponto exibido")).toBe("No passado");

    opened.send(eventMessage(goal(5, { minute: 30, second: 0 }), 2));
    await waitFor(() => expect(slider().max).toBe("5"));
    expect([status("Placar"), clock(), onThePitch(), slider().value]).toEqual([
      "Aurora 0 x 0 Boreal",
      "10:00 1º tempo",
      NINA,
      "2",
    ]);
    expect(timeline()).toHaveLength(1);

    click("Voltar ao vivo");
    expect([status("Placar"), clock(), status("Ponto exibido"), slider().value]).toEqual([
      "Aurora 2 x 0 Boreal",
      "30:00 1º tempo",
      "Ao vivo",
      "5",
    ]);
    expect(onThePitch()).toBe("Gol de Lia Duarte (Aurora), no ataque, pelo centro");
    expect(timeline()).toHaveLength(3);
    expect(live().hosted(REPLAY_ID).state).toBe("PLAYING");
    expect(live().streams).toHaveLength(1);
    expect(opened.closed).toBe(false);
  });

  it("takes in a late event of that point, with its Scoreboard read again", async () => {
    const opened = await watching();
    opened.send(eventMessage(START));
    opened.send(eventMessage(GOAL, 1));
    opened.send(eventMessage(PASS_AFTER, 1));
    await waitFor(() => expect(slider().max).toBe("4"));
    await rewound(3, 1);
    live().hang(scoreboardAt(3));
    live().answer(scoreboardAt(4), { index: 4, home: 2, away: 0 });

    opened.send(eventMessage(goal(2, { minute: 26, second: 0 }), 1));
    await waitFor(() => expect(timeline()).toHaveLength(3));
    await waitFor(() => expect(live().hanging).toBe(1));
    const meanwhile = [status("Placar"), clock()];
    live().release(scoreboardAt(3), { index: 3, home: 2, away: 0 });

    await waitFor(() => expect(status("Placar")).toBe("Aurora 2 x 0 Boreal"));
    expect(meanwhile).toEqual(["Aurora 1 x 0 Boreal", "26:00 1º tempo"]);
    expect(slider().value).toBe("3");
  });

  it("does not change with a late event after that point nor with a repeated one", async () => {
    const opened = await watching();
    opened.send(eventMessage(START));
    opened.send(eventMessage(PASS));
    opened.send(eventMessage(PASS_AFTER));
    await waitFor(() => expect(slider().max).toBe("4"));
    await rewound(2);
    live().hang(scoreboardAt(2));
    live().answer(scoreboardAt(4), { index: 4, home: 1, away: 0 });

    opened.send(eventMessage(GOAL, 1));
    opened.send(eventMessage(PASS, 1));
    opened.send(eventMessage(pass(5), 1));
    await waitFor(() => expect(slider().max).toBe("5"));
    click("10x");
    await waitFor(() => expect(chosenSpeeds()).toEqual(["10x"]));

    expect(live().hanging).toBe(0);
    expect([status("Placar"), clock(), slider().value]).toEqual(["Aurora 0 x 0 Boreal", "10:00 1º tempo", "2"]);
    expect(timeline()).toHaveLength(1);
  });

  it("never shows the Scoreboard of a point it has left", async () => {
    await watchingPlayed();
    live().hang(scoreboardAt(3));
    live().hang(scoreboardAt(2));
    live().answer(scoreboardAt(1), { index: 1, home: 0, away: 0 });
    goTo(3);
    await waitFor(() => expect(live().hanging).toBe(1));

    goTo(1);
    const onArrival = status("Placar");
    await waitFor(() => expect(status("Placar")).toBe("Aurora 0 x 0 Boreal"));
    await waitFor(() => expect(live().hanging).toBe(0));
    goTo(2);
    await waitFor(() => expect(live().hanging).toBe(1));
    click("Voltar ao vivo");

    await waitFor(() => expect(live().hanging).toBe(0));
    expect(onArrival).toBe("Aurora x Boreal");
    expect(status("Placar")).toBe("Aurora 1 x 0 Boreal");
    expect(status("Ponto exibido")).toBe("Ao vivo");
  });

  it("asks for the Scoreboard again, after a delay, until it is answered", async () => {
    await watchingPlayed();
    live().fail(scoreboardAt(2), 503, "common.dependency-unavailable");
    goTo(2);
    await waitFor(() => expect(timer.pending).toBe(1));
    const shown = status("Placar");

    live().answer(scoreboardAt(2), { index: 2, home: 0, away: 0 });
    act(() => timer.advance(1000));

    await waitFor(() => expect(status("Placar")).toBe("Aurora 0 x 0 Boreal"));
    expect(shown).toBe("Aurora x Boreal");
    expect(timer.pending).toBe(0);
  });

  it("asks no more once it leaves that point", async () => {
    await watchingPlayed();
    live().fail(scoreboardAt(2), 503, "common.dependency-unavailable");
    goTo(2);
    await waitFor(() => expect(timer.pending).toBe(1));

    click("Voltar ao vivo");

    expect(timer.pending).toBe(0);
  });

  it("goes event by event, from the first to the last one published and never beyond", async () => {
    await watchingPlayed();
    for (const index of [1, 2, 3]) live().answer(scoreboardAt(index), { index, home: index === 3 ? 1 : 0, away: 0 });
    const atLive = [available("Próximo evento"), available("Voltar ao vivo")];
    click("Próximo evento");
    const afterNext = [slider().value, status("Ponto exibido")];

    const back = [1, 2, 3].map(() => {
      click("Evento anterior");
      return slider().value;
    });
    const atTheFirst = [available("Evento anterior"), available("Próximo evento")];
    const forth = [1, 2, 3].map(() => {
      click("Próximo evento");
      return [slider().value, status("Ponto exibido")];
    });

    expect(atLive).toEqual([false, false]);
    expect(afterNext).toEqual(["4", "Ao vivo"]);
    expect(back).toEqual(["3", "2", "1"]);
    expect(atTheFirst).toEqual([false, true]);
    expect(forth).toEqual([
      ["2", "No passado"],
      ["3", "No passado"],
      ["4", "Ao vivo"],
    ]);
    expect([slider().min, slider().max]).toEqual(["1", "4"]);
  });

  it("is live again at the end of the slider", async () => {
    await watchingPlayed();
    await rewound(1);

    goTo(4);

    expect([status("Ponto exibido"), status("Placar")]).toEqual(["Ao vivo", "Aurora 1 x 0 Boreal"]);
  });

  it("announces on return, once and in order, what came meanwhile", async () => {
    const opened = await watchingPlayed();
    const log = screen.getByRole("log", { name: "Momentos principais" });
    const before = [...log.children];
    await rewound(2);

    opened.send(eventMessage(shot(5), 1));
    opened.send(eventMessage(goal(6), 2));
    await waitFor(() => expect(slider().max).toBe("6"));
    const whileRewound = [...log.children];
    click("Voltar ao vivo");
    const onReturn = [...log.children];
    goTo(2);
    click("Voltar ao vivo");

    expect(before).toHaveLength(2);
    expect(whileRewound).toEqual(before);
    expect(announced()).toEqual([
      "Início do 1º tempo. 1º tempo, 00:00",
      "Gol de Lia Duarte (Aurora). 1º tempo, 23:05",
      "Chute de Lia Duarte (Aurora), defendido. 1º tempo, 00:05",
      "Gol de Lia Duarte (Aurora). 1º tempo, 00:06",
    ]);
    expect(onReturn.slice(0, 2).every((line, position) => line === before[position])).toBe(true);
    expect([...log.children].every((line, position) => line === onReturn[position])).toBe(true);
  });
});

describe("ReplayScreen, of a Replay that is over", () => {
  it.each([
    ["COMPLETED", "Concluído"],
    ["ENDED", "Encerrado"],
  ])("stays at the past point when it is %s meanwhile, and goes to the end from there", async (state, label) => {
    const opened = await watchingPlayed();
    await rewound(2);

    opened.send({ type: "STATE", state });

    expect(await screen.findByText(label)).toBeDefined();
    expect([status("Ponto exibido"), status("Placar")]).toEqual(["No passado", "Aurora 0 x 0 Boreal"]);
    expect(COMMANDS.filter(available)).toEqual([]);
    click("Ir para o fim");
    expect([status("Ponto exibido"), status("Placar")]).toEqual(["No fim", "Aurora 1 x 0 Boreal"]);
  });

  it.each(["COMPLETED", "ENDED"])("goes back in one opened when already %s", async (state) => {
    live().host(replayBody(MATCH, { state }));
    live().answer(historyFrom(1), { items: PLAYED });
    openScreen();
    (await stream()).send(snapshot(1, 0, state));
    await waitFor(() => expect(status("Placar")).toBe("Aurora 1 x 0 Boreal"));
    const atTheEnd = status("Ponto exibido");

    await rewound(2);

    expect(atTheEnd).toBe("No fim");
    expect(clock()).toBe("10:00 1º tempo");
    expect(COMMANDS.filter(available)).toEqual([]);
  });
});

describe("ReplayScreen, when the Replay expires while in the past", () => {
  it.each([
    ["the connection", (opened: LiveStream) => opened.close(1000)],
    [
      "a Scoreboard",
      () => {
        live().fail(scoreboardAt(1), 404, "live.replay-not-found");
        goTo(1);
      },
    ],
    [
      "a command",
      () => {
        live().fail(PAUSE, 404, "live.replay-not-found");
        click("Pausar");
      },
    ],
    [
      "the reading after a command that failed",
      () => {
        live().fail(PAUSE, 503, "common.dependency-unavailable");
        live().fail(REPLAY, 404, "live.replay-not-found");
        click("Pausar");
      },
    ],
  ])("says so by %s, keeps the point shown and still returns to the last one", async (_which, expire) => {
    const opened = await watchingPlayed();
    await rewound(2);

    expire(opened);
    await waitFor(() => expect(screen.getByRole("alert").textContent).toContain(NOT_FOUND));
    const point = slider().value;
    goTo(3);
    goTo(4);
    const stillAvailable = [...COMMANDS, "Evento anterior", "Próximo evento"].filter(available);

    expect(stillAvailable).toEqual([]);
    expect(slider().getAttribute("aria-disabled")).toBe("true");
    expect([slider().value, status("Ponto exibido")]).toEqual([point, "No passado"]);
    await waitFor(() => expect(opened.closed).toBe(true));
    click("Ir para o fim");
    expect([status("Placar"), clock(), status("Ponto exibido"), status("Conexão")]).toEqual([
      "Aurora 1 x 0 Boreal",
      "24:15 1º tempo",
      "No fim",
      "",
    ]);
    expect(timer.pending).toBe(0);
    expect(live().streams).toHaveLength(1);
  });
});

describe("ReplayScreen, once left with something pending", () => {
  it.each([
    ["a command", PAUSE, () => click("Pausar")],
    ["the Scoreboard of a past point", scoreboardAt(2), () => goTo(2)],
  ])("drops %s", async (_which, request, ask) => {
    await watchingPlayed();
    live().hang(request);
    ask();
    await waitFor(() => expect(live().hanging).toBe(1));

    cleanup();

    await waitFor(() => expect(live().hanging).toBe(0));
    expect(timer.pending).toBe(0);
  });

  it("ends the waits to ask again", async () => {
    await watchingPlayed();
    live().fail(scoreboardAt(2), 503, "common.dependency-unavailable");
    live().fail(PAUSE, 503, "common.dependency-unavailable");
    live().fail(REPLAY, 503, "common.dependency-unavailable");
    goTo(2);
    click("Pausar");
    await waitFor(() => expect(timer.pending).toBe(2));

    cleanup();

    expect(timer.pending).toBe(0);
  });
});

describe("ReplayScreen, only with the keyboard", () => {
  it("pauses, resumes, speeds up, goes back, returns to the live point and ends, without losing the focus", async () => {
    const user = userEvent.setup();
    await watchingPlayed();
    live().answer(scoreboardAt(3), { index: 3, home: 1, away: 0 });
    async function reach(name: string): Promise<HTMLElement> {
      const target = button(name);
      for (let presses = 0; document.activeElement !== target && presses < 20; presses += 1) await user.tab();
      expect(document.activeElement).toBe(target);
      return target;
    }

    const toggle = await reach("Pausar");
    await user.keyboard("{Enter}");
    await screen.findByText("Pausado");
    await waitFor(() => expect(available("Retomar")).toBe(true));
    expect(document.activeElement).toBe(toggle);
    await user.keyboard(" ");
    await screen.findByText("Em reprodução");
    await waitFor(() => expect(available("Pausar")).toBe(true));
    expect(document.activeElement).toBe(toggle);

    const fast = await reach("30x");
    await user.keyboard("{Enter}");
    await waitFor(() => expect(chosenSpeeds()).toEqual(["30x"]));
    expect(document.activeElement).toBe(fast);

    const previous = await reach("Evento anterior");
    await user.keyboard("{Enter}");
    expect([status("Ponto exibido"), slider().value]).toEqual(["No passado", "3"]);
    expect(document.activeElement).toBe(previous);

    const back = await reach("Voltar ao vivo");
    await user.keyboard("{Enter}");
    expect(status("Ponto exibido")).toBe("Ao vivo");
    expect(available("Voltar ao vivo")).toBe(false);
    expect(document.activeElement).toBe(back);

    const end = await reach("Encerrar");
    await user.keyboard("{Enter}");
    expect(document.activeElement).toBe(button("Cancelar"));
    await user.tab();
    const inOrder = [document.activeElement];
    await user.tab();
    inOrder.push(document.activeElement);
    await user.tab({ shift: true });
    inOrder.push(document.activeElement);
    expect(inOrder).toEqual([button("Encerrar Replay"), button("Cancelar"), button("Encerrar Replay")]);
    await user.keyboard("{Escape}");
    await closedOnTheTrigger();
    expect(available("Encerrar")).toBe(true);

    await user.keyboard("{Enter}");
    expect(document.activeElement).toBe(button("Cancelar"));
    await user.tab();
    await user.keyboard("{Enter}");
    await screen.findByText("Encerrado");
    await closedOnTheTrigger();
    expect(available("Encerrar")).toBe(false);
    expect(button("Encerrar")).toBe(end);
    expect(live().hosted(REPLAY_ID).state).toBe("ENDED");
  });
});
