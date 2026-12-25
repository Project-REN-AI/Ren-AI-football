// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { type KeyMoment, keyMoment, type TeamNamesBySide } from "./key-moment";
import type { MatchEvent, Period } from "./match-event";

const LATEST_EVENTS_LIMIT = 6;

export type ReplayState = "PLAYING" | "PAUSED" | "COMPLETED" | "ENDED";

/** Whether a Replay in `state` publishes no more events and takes no more commands, for good. */
export function isOver(state: ReplayState | null): boolean {
  return state === "COMPLETED" || state === "ENDED";
}

/** How many times faster than the Match a Replay can play. */
export const REPLAY_SPEEDS = [1, 2, 5, 10, 30] as const;

export type ReplaySpeed = (typeof REPLAY_SPEEDS)[number];

/** A Replay: its state, its speed and the Match of the catalog it reproduces. */
export interface Replay {
  readonly id: string;
  readonly match: string;
  readonly state: ReplayState;
  readonly speed: ReplaySpeed;
  readonly versions: { readonly events: number; readonly freezeFrames?: number };
  /** Whether any event has a freeze frame; absent when `live` does not know. */
  readonly hasFreezeFrames?: boolean;
}

/** Whether the Match has freeze frames and none of them is of an event, so that no event ever shows the players. */
export function playersNeverShown({ hasFreezeFrames, versions }: Replay): boolean {
  return versions.freezeFrames !== undefined && hasFreezeFrames === false;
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

/** What the events up to one point of a Replay tell. */
export interface ReplayPoint {
  /** The furthest point of the Match among the events, so it never goes back. */
  readonly clock: MatchTime | null;
  /** The few events of largest index, in ascending order, the current one last; the same array until one changes. */
  readonly latestEvents: readonly MatchEvent[];
  /** The key moments, the latest of the Match first; the same array until one changes. */
  readonly moments: readonly KeyMoment[];
}

const START: ReplayPoint = { clock: null, latestEvents: [], moments: [] };

function clockWith(clock: MatchTime | null, event: MatchEvent): MatchTime {
  if (clock !== null && !isAfter(event, clock)) return clock;
  return { period: event.period, minute: event.minute, second: event.second };
}

function latestWith(events: readonly MatchEvent[], event: MatchEvent): readonly MatchEvent[] {
  const latest = [...events, event].toSorted((left, right) => left.index - right.index).slice(-LATEST_EVENTS_LIMIT);
  return latest.includes(event) ? latest : events;
}

function momentsWith(moments: readonly KeyMoment[], moment: KeyMoment | null): readonly KeyMoment[] {
  if (moment === null) return moments;
  const known = moments.find(({ key }) => key === moment.key);
  if (known !== undefined && known.index < moment.index) return moments;
  return [...moments.filter((other) => other !== known), moment].toSorted((left, right) => right.index - left.index);
}

/**
 * What one viewer has of a Replay: its events by index, so that a repeated one changes nothing and a late one takes
 * its place.
 */
export class ReplayRecord implements ReplayPoint {
  readonly #teams: TeamNamesBySide;
  readonly #events = new Map<number, MatchEvent>();
  #contiguousIndex = 0;
  #latestIndex = 0;
  #latest = START;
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

  get clock(): MatchTime | null {
    return this.#latest.clock;
  }

  get latestEvents(): readonly MatchEvent[] {
    return this.#latest.latestEvents;
  }

  get moments(): readonly KeyMoment[] {
    return this.#latest.moments;
  }

  /** The key moments added to be announced, in the order they came, each once. */
  get announcements(): readonly KeyMoment[] {
    return this.#announcements;
  }

  /** What the events of an index up to `index` tell. */
  upTo(index: number): ReplayPoint {
    return [...this.#events.values()]
      .filter((event) => event.index <= index)
      .reduce((point, event) => this.#pointWith(point, event), START);
  }

  /**
   * Keeps `event`, and announces its key moment when `announce` and nothing told that moment before. Answers whether
   * the event is new, late, which is new but of an index smaller than the latest, or repeated.
   */
  add(event: MatchEvent, { announce }: { readonly announce: boolean }): "new" | "late" | "repeated" {
    if (this.#events.has(event.index)) return "repeated";
    this.#events.set(event.index, event);
    while (this.#events.has(this.#contiguousIndex + 1)) this.#contiguousIndex += 1;
    if (announce) this.#announce(keyMoment(event, this.#teams));
    this.#latest = this.#pointWith(this.#latest, event);
    if (event.index < this.#latestIndex) return "late";
    this.#latestIndex = event.index;
    return "new";
  }

  #pointWith({ clock, latestEvents, moments }: ReplayPoint, event: MatchEvent): ReplayPoint {
    return {
      clock: clockWith(clock, event),
      latestEvents: latestWith(latestEvents, event),
      moments: momentsWith(moments, keyMoment(event, this.#teams)),
    };
  }

  #announce(moment: KeyMoment | null): void {
    if (moment === null || this.#latest.moments.some(({ key }) => key === moment.key)) return;
    this.#announcements = [...this.#announcements, moment];
  }
}
