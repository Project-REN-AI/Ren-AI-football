// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Timer } from "../clock/timer";
import type { KeyMoment, TeamNamesBySide } from "../domain/key-moment";
import type { MatchEvent } from "../domain/match-event";
import type { ProblemCode } from "../domain/problem";
import { type MatchTime, ReplayRecord, type ReplayState } from "../domain/replay";
import { mergeScoreboards, type Scoreboard } from "../domain/scoreboard";
import type { ApiFailure } from "../http/api-request";
import type { ReplayMessage } from "./live-body";
import type { LiveClient } from "./live-client";

const RETRY_DELAYS_MILLISECONDS = [1000, 2000, 5000];
const LONGEST_RETRY_DELAY_MILLISECONDS = 10_000;
const REPLAY_EXPIRED = 1000;
const POLICY_VIOLATION = 1008;
const INTERNAL_ERROR: ApiFailure = { code: "common.internal-error" as ProblemCode };

/** The failure of a Replay that does not exist, expired or is not of the Match. */
export const REPLAY_NOT_FOUND: ApiFailure = { code: "live.replay-not-found" as ProblemCode };

/** What the screen shows of a Replay. */
export interface ReplayView {
  readonly connection: "connecting" | "open" | "reconnecting" | "closed";
  readonly state: ReplayState | null;
  readonly scoreboard: Scoreboard | null;
  readonly clock: MatchTime | null;
  /** The latest events in ascending order, the current one last. */
  readonly latestEvents: readonly MatchEvent[];
  readonly moments: readonly KeyMoment[];
  readonly announcements: readonly KeyMoment[];
  /** Why the Replay cannot go on; only with the connection closed for good. */
  readonly failure: ApiFailure | null;
}

/** The view before anything is known of the Replay. */
export const EMPTY_REPLAY_VIEW: ReplayView = {
  connection: "connecting",
  state: null,
  scoreboard: null,
  clock: null,
  latestEvents: [],
  moments: [],
  announcements: [],
  failure: null,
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

function retryDelay(failures: number): number {
  return RETRY_DELAYS_MILLISECONDS[failures] ?? LONGEST_RETRY_DELAY_MILLISECONDS;
}

class ReplaySession {
  readonly #options: ReplaySessionOptions;
  readonly #record: ReplayRecord;
  readonly #ended = new AbortController();
  readonly #signal: AbortSignal;
  #view = EMPTY_REPLAY_VIEW;
  #historyFrom: number | null = 1;
  #failures = 0;
  #correction: "none" | "running" | "outdated" = "none";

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
        this.#publish({ connection: "closed", failure: ending });
        this.#ended.abort();
      }
    }
  }

  async #connect(): Promise<Ending> {
    const { client, match, replay } = this.#options;
    const found = await client.getReplay(replay, this.#signal);
    if (!found.ok) return this.#endingOf(found.failure);
    if (found.value.match !== match) return REPLAY_NOT_FOUND;
    this.#publish({ state: found.value.state });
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

  #endingOf(failure: ApiFailure): Ending {
    return failure.code === REPLAY_NOT_FOUND.code ? failure : "retry";
  }

  async #readHistory(): Promise<Ending | null> {
    while (this.#historyFrom !== null) {
      const page = await this.#options.client.listEvents(this.#options.replay, this.#historyFrom, this.#signal);
      if (!page.ok) return this.#endingOf(page.failure);
      for (const event of page.value.items) this.#record.add(event, { announce: false });
      this.#historyFrom = page.value.next ?? null;
      this.#publish({});
    }
    return null;
  }

  #receive(message: ReplayMessage): void {
    switch (message.type) {
      case "SNAPSHOT":
        this.#failures = 0;
        this.#publish({ connection: "open", state: message.state, scoreboard: this.#merged(message.scoreboard) });
        break;
      case "EVENT":
        if (this.#record.add(message.event, { announce: true }) === "late") this.#correctScoreboard();
        this.#publish({ scoreboard: this.#merged(message.scoreboard) });
        break;
      case "STATE":
        this.#publish({ state: message.state });
        break;
    }
  }

  #merged(scoreboard: Scoreboard): Scoreboard {
    const { scoreboard: known } = this.#view;
    return known === null ? scoreboard : mergeScoreboards(known, scoreboard);
  }

  #correctScoreboard(): void {
    const running = this.#correction !== "none";
    this.#correction = running ? "outdated" : "running";
    if (!running) void this.#readScoreboard();
  }

  async #readScoreboard(): Promise<void> {
    let failures = 0;
    while (this.#correction !== "none" && !this.#signal.aborted) {
      this.#correction = "running";
      const { client, replay, timer } = this.#options;
      const read = await client.getScoreboard(replay, this.#record.latestIndex, this.#signal);
      if (read.ok) {
        failures = 0;
        this.#publish({ scoreboard: this.#merged(read.value) });
        if (this.#correction === "running") this.#correction = "none";
      } else {
        await timer.wait(retryDelay(failures++), this.#signal);
      }
    }
  }

  #publish(change: Partial<ReplayView>): void {
    if (this.#signal.aborted) return;
    const { clock, latestEvents, moments, announcements } = this.#record;
    this.#view = { ...this.#view, ...change, clock, latestEvents, moments, announcements };
    this.#options.onChange(this.#view);
  }
}

/**
 * Follows a Replay until `signal` aborts or the Replay cannot go on: reads what it has already shown, without
 * announcing it, watches it and, when the connection drops, connects again after a delay, longer
 * after each failure up to a limit. One connection at a time. Calls `onChange` with each new view, and never after `signal` aborts.
 */
export function followReplay(options: ReplaySessionOptions): Promise<void> {
  return new ReplaySession(options).run();
}
