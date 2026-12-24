// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { type KeyMoment, keyMoment, type TeamNamesBySide } from "./key-moment";
import type { MatchEvent, Period } from "./match-event";

const LATEST_EVENTS_LIMIT = 6;

export type ReplayState = "PLAYING" | "PAUSED" | "COMPLETED" | "ENDED";

/** A Replay: its state and the Match of the catalog it reproduces. */
export interface Replay {
  readonly id: string;
  readonly match: string;
  readonly state: ReplayState;
}

/** A point of the clock of the Match. */
export interface MatchTime {
  readonly period: Period;
  readonly minute: number;
  readonly second: number;
}

function isAfter(left: MatchTime, right: MatchTime): boolean {
  return (left.period - right.period || left.minute - right.minute || left.second - right.second) > 0;
}

/**
 * What one viewer has of a Replay: its events by index, so that a repeated one changes nothing and a late one takes
 * its place.
 */
export class ReplayRecord {
  readonly #teams: TeamNamesBySide;
  readonly #events = new Map<number, MatchEvent>();
  #contiguousIndex = 0;
  #latestIndex = 0;
  #clock: MatchTime | null = null;
  #latestEvents: readonly MatchEvent[] = [];
  #moments: readonly KeyMoment[] = [];
  #announcements: readonly KeyMoment[] = [];

  constructor(teams: TeamNamesBySide) {
    this.#teams = teams;
  }

  /** The largest index with no gap before it; 0 with no event. */
  get contiguousIndex(): number {
    return this.#contiguousIndex;
  }

  /** The largest index; 0 with no event. */
  get latestIndex(): number {
    return this.#latestIndex;
  }

  /** The furthest point of the Match among the events, so it never goes back. */
  get clock(): MatchTime | null {
    return this.#clock;
  }

  /** The few events of largest index, in ascending order, the current one last; the same array until one changes. */
  get latestEvents(): readonly MatchEvent[] {
    return this.#latestEvents;
  }

  /** The key moments, the latest of the Match first; the same array until one changes. */
  get moments(): readonly KeyMoment[] {
    return this.#moments;
  }

  /** The key moments added to be announced, in the order they came, each once. */
  get announcements(): readonly KeyMoment[] {
    return this.#announcements;
  }

  /**
   * Keeps `event`, and announces its key moment when `announce` and nothing told that moment before. Answers whether
   * the event is new, late, which is new but of an index smaller than the latest, or repeated.
   */
  add(event: MatchEvent, { announce }: { readonly announce: boolean }): "new" | "late" | "repeated" {
    if (this.#events.has(event.index)) return "repeated";
    this.#events.set(event.index, event);
    while (this.#events.has(this.#contiguousIndex + 1)) this.#contiguousIndex += 1;
    if (this.#clock === null || isAfter(event, this.#clock)) {
      this.#clock = { period: event.period, minute: event.minute, second: event.second };
    }
    this.#keepLatest(event);
    this.#tell(keyMoment(event, this.#teams), announce);
    if (event.index < this.#latestIndex) return "late";
    this.#latestIndex = event.index;
    return "new";
  }

  #keepLatest(event: MatchEvent): void {
    const latest = [...this.#latestEvents, event]
      .toSorted((left, right) => left.index - right.index)
      .slice(-LATEST_EVENTS_LIMIT);
    if (latest.includes(event)) this.#latestEvents = latest;
  }

  #tell(moment: KeyMoment | null, announce: boolean): void {
    if (moment === null) return;
    const known = this.#moments.find(({ key }) => key === moment.key);
    if (known !== undefined && known.index < moment.index) return;
    this.#moments = [...this.#moments.filter((other) => other !== known), moment].toSorted(
      (left, right) => right.index - left.index,
    );
    if (announce && known === undefined) this.#announcements = [...this.#announcements, moment];
  }
}
