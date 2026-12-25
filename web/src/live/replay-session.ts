// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Timer } from "../clock/timer";
import type { KeyMoment, TeamNamesBySide } from "../domain/key-moment";
import type { MatchEvent } from "../domain/match-event";
import type { ProblemCode } from "../domain/problem";
import {
  isOver,
  playersNeverShown,
  type Replay,
  type ReplayPoint,
  ReplayRecord,
  type ReplaySpeed,
  type ReplayState,
} from "../domain/replay";
import { mergeScoreboards, type Scoreboard } from "../domain/scoreboard";
import type { ApiFailure, ApiResult } from "../http/api-request";
import type { ReplayMessage } from "./live-body";
import type { LiveClient, ReplayCommand } from "./live-client";

const RETRY_DELAYS_MILLISECONDS = [1000, 2000, 5000];
const LONGEST_RETRY_DELAY_MILLISECONDS = 10_000;
const REPLAY_EXPIRED = 1000;
const POLICY_VIOLATION = 1008;
const INTERNAL_ERROR: ApiFailure = { code: "common.internal-error" as ProblemCode };

/** The failure of a Replay that does not exist, expired or is not of the Match. */
export const REPLAY_NOT_FOUND: ApiFailure = { code: "live.replay-not-found" as ProblemCode };

/** How the last command of the viewer goes: it waits for the answer, failed, or neither. */
export interface CommandProgress {
  readonly pending: boolean;
  readonly failure: ApiFailure | null;
}

const NO_COMMAND: CommandProgress = { pending: false, failure: null };

/**
 * What the screen shows of a Replay. The Scoreboard, the clock, the latest events and the moments are all of the point
 * shown: the live one or, once rewound, the past one.
 */
export interface ReplayView extends ReplayPoint {
  readonly connection: "connecting" | "open" | "reconnecting" | "closed";
  readonly state: ReplayState | null;
  readonly speed: ReplaySpeed | null;
  readonly scoreboard: Scoreboard | null;
  /** Whether no event of the Replay shows the players although the Match has freeze frames. */
  readonly playersNeverShown: boolean;
  /**
   * How many events of the whole Replay are missing. While it is not 0, the Scoreboard and the moments of any point, past
   * ones included, may be incomplete. It only falls once the Scoreboard shown counts the late events.
   */
  readonly missingEvents: number;
  /** The largest index published to the viewer; 0 with no event. */
  readonly latestIndex: number;
  /** The index of the past point shown; `null` at the live one. */
  readonly rewoundTo: number | null;
  /** The key moments to announce. Those that come while rewound wait for the return to the live point. */
  readonly announcements: readonly KeyMoment[];
  readonly command: CommandProgress;
  /** Why the Replay cannot go on; only with the connection closed for good. */
  readonly failure: ApiFailure | null;
}

/** The view before anything is known of the Replay. */
export const EMPTY_REPLAY_VIEW: ReplayView = {
  connection: "connecting",
  state: null,
  speed: null,
  scoreboard: null,
  playersNeverShown: false,
  missingEvents: 0,
  clock: null,
  latestEvents: [],
  moments: [],
  latestIndex: 0,
  rewoundTo: null,
  announcements: [],
  command: NO_COMMAND,
  failure: null,
};

/** What a viewer does with the Replay followed. */
export interface ReplayControls {
  /** Sends `command`, unless another one waits for its answer or the Replay cannot go on. */
  command(command: ReplayCommand): void;
  /**
   * Shows the point of the event `index`, already published, and sends nothing to the Replay, which goes on. The
   * latest index, or a larger one, is the live point. Does nothing once the Replay cannot go on.
   */
  goTo(index: number): void;
  /** Shows the live point again, even when the Replay cannot go on. */
  returnToLive(): void;
}

/** The controls before there is a Replay to follow: they do nothing. */
export const INERT_REPLAY_CONTROLS: ReplayControls = {
  command: () => undefined,
  goTo: () => undefined,
  returnToLive: () => undefined,
};

export interface ReplaySessionOptions {
  readonly client: LiveClient;
  readonly timer: Timer;
  readonly replay: string;
  readonly match: string;
  readonly teams: TeamNamesBySide;
  readonly signal: AbortSignal;
  readonly onChange: (view: ReplayView) => void;
}

type Ending = ApiFailure | "retry";
type Known = Pick<
  ReplayView,
  "connection" | "state" | "speed" | "scoreboard" | "playersNeverShown" | "missingEvents" | "command" | "failure"
>;

interface PastPoint extends ReplayPoint {
  readonly index: number;
  readonly scoreboard: Scoreboard | null;
}

function retryDelay(failures: number): number {
  return RETRY_DELAYS_MILLISECONDS[failures] ?? LONGEST_RETRY_DELAY_MILLISECONDS;
}

function endingOf(failure: ApiFailure): Ending {
  return failure.code === REPLAY_NOT_FOUND.code ? failure : "retry";
}

class ReplaySession implements ReplayControls {
  readonly #options: ReplaySessionOptions;
  readonly #record: ReplayRecord;
  readonly #ended = new AbortController();
  readonly #signal: AbortSignal;
  #known: Known = EMPTY_REPLAY_VIEW;
  #past: PastPoint | null = null;
  #pastReading = new AbortController();
  #pastIsRead = true;
  #missingShown = 0;
  #announcements: readonly KeyMoment[] = [];
  #historyFrom: number | null = 1;
  #failures = 0;
  #correction: "none" | "running" | "outdated" = "none";
  #statesTold = 0;
  #commandsAnswered = 0;
  #readingsAsked = 0;
  #latestReading = 0;
  #confirmation = new AbortController();

  constructor(options: ReplaySessionOptions) {
    this.#options = options;
    this.#record = new ReplayRecord(options.teams);
    this.#signal = AbortSignal.any([options.signal, this.#ended.signal]);
  }

  async run(): Promise<void> {
    while (!this.#signal.aborted) {
      const ending = await this.#connect();
      if (ending === "retry") {
        this.#publish({ connection: "reconnecting" });
        await this.#options.timer.wait(retryDelay(this.#failures++), this.#signal);
      } else {
        this.#close(ending);
      }
    }
  }

  command(command: ReplayCommand): void {
    if (this.#signal.aborted || this.#known.command.pending) return;
    void this.#send(command);
  }

  goTo(index: number): void {
    if (this.#signal.aborted) return;
    const point = Math.max(1, index);
    if (point >= this.#record.latestIndex) this.returnToLive();
    else if (point !== this.#past?.index) this.#showPast(point, null);
  }

  returnToLive(): void {
    this.#pastReading.abort();
    this.#past = null;
    this.#pastIsRead = true;
    this.#show();
  }

  async #connect(): Promise<Ending> {
    const { client, replay } = this.#options;
    const found = await this.#readReplay(this.#signal);
    if (!found.ok) return endingOf(found.failure);
    const interrupted = await this.#readHistory();
    if (interrupted !== null) return interrupted;
    if (this.#signal.aborted) return "retry";
    const code = await client.watch(replay, this.#record.contiguousIndex, {
      signal: this.#signal,
      onMessage: (message) => this.#receive(message),
    });
    if (code === REPLAY_EXPIRED) return REPLAY_NOT_FOUND;
    return code === POLICY_VIOLATION ? INTERNAL_ERROR : "retry";
  }

  #close(failure: ApiFailure): void {
    this.#publish({ connection: "closed", command: NO_COMMAND, failure });
    this.#ended.abort();
  }

  async #readReplay(signal: AbortSignal): Promise<ApiResult<Replay>> {
    const { client, match, replay } = this.#options;
    const statesTold = this.#statesTold;
    const commandsAnswered = this.#commandsAnswered;
    const reading = (this.#readingsAsked += 1);
    const found = await client.getReplay(replay, signal);
    if (!found.ok) return found;
    if (found.value.match !== match) return { ok: false, failure: REPLAY_NOT_FOUND };
    if (!signal.aborted && commandsAnswered === this.#commandsAnswered && reading > this.#latestReading) {
      this.#latestReading = reading;
      this.#learn(found.value, statesTold);
    }
    return found;
  }

  async #readHistory(): Promise<Ending | null> {
    while (this.#historyFrom !== null) {
      const page = await this.#options.client.listEvents(this.#options.replay, this.#historyFrom, this.#signal);
      if (!page.ok) return endingOf(page.failure);
      for (const event of page.value.items) this.#record.add(event, { announce: false });
      this.#historyFrom = page.value.next ?? null;
      this.#publish({});
    }
    return null;
  }

  async #send(command: ReplayCommand): Promise<void> {
    const { client, replay } = this.#options;
    const statesTold = this.#statesTold;
    this.#confirmation.abort();
    this.#publish({ command: { pending: true, failure: null } });
    const answer = await client.command(replay, command, this.#signal);
    if (this.#signal.aborted) return;
    this.#commandsAnswered += 1;
    if (answer.ok) {
      this.#learn(answer.value, statesTold, { command: NO_COMMAND });
    } else if (endingOf(answer.failure) === "retry") {
      this.#publish({ command: { pending: false, failure: answer.failure } });
      this.#confirmation = new AbortController();
      const signal = AbortSignal.any([this.#signal, this.#confirmation.signal]);
      await this.#untilAnswered(
        () => this.#readReplay(signal),
        signal,
        ({ state }) => isOver(state),
      );
    } else {
      this.#close(answer.failure);
    }
  }

  #learn(replay: Replay, statesTold: number, change: Partial<Known> = {}): void {
    const { speed, state } = replay;
    this.#publish({
      ...change,
      speed,
      playersNeverShown: playersNeverShown(replay),
      ...(statesTold === this.#statesTold ? { state } : {}),
    });
  }

  async #untilAnswered<T extends object>(
    ask: () => Promise<ApiResult<T>>,
    signal: AbortSignal,
    accepts: (value: T) => boolean = () => true,
  ): Promise<T | null> {
    for (let attempts = 0; !signal.aborted; attempts += 1) {
      const answer = await ask();
      if (signal.aborted) break;
      if (answer.ok && accepts(answer.value)) return answer.value;
      const ending = answer.ok ? "retry" : endingOf(answer.failure);
      if (ending === "retry") await this.#options.timer.wait(retryDelay(attempts), signal);
      else this.#close(ending);
    }
    return null;
  }

  #receive(message: ReplayMessage): void {
    switch (message.type) {
      case "SNAPSHOT":
        this.#failures = 0;
        this.#statesTold += 1;
        this.#publish({
          connection: "open",
          state: message.state,
          scoreboard: this.#merged(message.scoreboard),
          missingEvents: Math.max(this.#known.missingEvents, message.missingEvents),
        });
        break;
      case "EVENT":
        this.#keep(message.event);
        this.#publish({ scoreboard: this.#merged(message.scoreboard) });
        break;
      case "STATE":
        this.#statesTold += 1;
        this.#publish({ state: message.state });
        break;
      case "GAP":
        this.#publish({ missingEvents: message.missingEvents });
        break;
    }
  }

  #keep(event: MatchEvent): void {
    if (this.#record.add(event, { announce: true }) !== "late") return;
    this.#correctScoreboard();
    if (this.#past !== null && event.index <= this.#past.index) this.#showPast(this.#past.index, this.#past.scoreboard);
  }

  #merged(scoreboard: Scoreboard): Scoreboard {
    const { scoreboard: known } = this.#known;
    return known === null ? scoreboard : mergeScoreboards(known, scoreboard);
  }

  #correctScoreboard(): void {
    const running = this.#correction !== "none";
    this.#correction = running ? "outdated" : "running";
    if (!running) void this.#readScoreboard();
  }

  async #readScoreboard(): Promise<void> {
    const { client, replay } = this.#options;
    while (this.#correction !== "none") {
      this.#correction = "running";
      const read = await this.#untilAnswered(
        () => client.getScoreboard(replay, this.#record.latestIndex, this.#signal),
        this.#signal,
      );
      if (read === null) return;
      if (this.#correction === "running") this.#correction = "none";
      this.#publish({ scoreboard: this.#merged(read) });
    }
  }

  #showPast(index: number, scoreboard: Scoreboard | null): void {
    this.#pastReading.abort();
    this.#pastReading = new AbortController();
    this.#past = { ...this.#record.upTo(index), index, scoreboard };
    this.#pastIsRead = false;
    this.#show();
    void this.#readPastScoreboard(this.#past, AbortSignal.any([this.#signal, this.#pastReading.signal]));
  }

  async #readPastScoreboard(past: PastPoint, signal: AbortSignal): Promise<void> {
    const { client, replay } = this.#options;
    const scoreboard = await this.#untilAnswered(() => client.getScoreboard(replay, past.index, signal), signal);
    if (scoreboard === null) return;
    this.#past = { ...past, scoreboard };
    this.#pastIsRead = true;
    this.#show();
  }

  #publish(change: Partial<Known>): void {
    if (this.#signal.aborted) return;
    const { state } = this.#known;
    this.#known = { ...this.#known, ...change, ...(isOver(state) ? { state } : {}) };
    this.#show();
  }

  #show(): void {
    if (this.#options.signal.aborted) return;
    const { clock, latestEvents, moments } = this.#past ?? this.#record;
    if (this.#past === null) this.#announcements = this.#record.announcements;
    const { missingEvents } = this.#known;
    const corrected = this.#correction === "none" && this.#pastIsRead;
    this.#missingShown = corrected ? missingEvents : Math.max(this.#missingShown, missingEvents);
    this.#options.onChange({
      ...this.#known,
      ...(this.#past === null ? {} : { scoreboard: this.#past.scoreboard }),
      missingEvents: this.#missingShown,
      clock,
      latestEvents,
      moments,
      latestIndex: this.#record.latestIndex,
      rewoundTo: this.#past?.index ?? null,
      announcements: this.#announcements,
    });
  }
}

/**
 * Follows a Replay until `signal` aborts or the Replay cannot go on: reads what it has already shown, without
 * announcing it, watches it and, when the connection drops, connects again after a delay, longer
 * after each failure up to a limit. One connection at a time. Calls `onChange` with each new view, and never after `signal` aborts.
 * Answers the controls of the Replay.
 */
export function followReplay(options: ReplaySessionOptions): ReplayControls {
  const session = new ReplaySession(options);
  void session.run();
  return session;
}
