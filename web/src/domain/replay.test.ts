// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { LIVE_BODIES } from "../live/live-body";
import { goal, matchEvent, pass } from "../testing/live-fixtures";
import type { MatchEvent } from "./match-event";
import { isOver, ReplayRecord } from "./replay";

const TEAMS = { HOME: "Aurora", AWAY: "Boreal" };
const ANNOUNCED = { announce: true };

function read(body: unknown): MatchEvent {
  const event = LIVE_BODIES.MatchEvent(body);
  if (event === null) throw new Error("not a MatchEvent");
  return event;
}

describe("ReplayRecord", () => {
  it("is empty before the first event", () => {
    const { clock, contiguousIndex, latestIndex, latestEvents, moments, announcements } = new ReplayRecord(TEAMS);

    expect({ clock, contiguousIndex, latestIndex, latestEvents, moments, announcements }).toEqual({
      clock: null,
      contiguousIndex: 0,
      latestIndex: 0,
      latestEvents: [],
      moments: [],
      announcements: [],
    });
  });

  it("tells a new event from a late and from a repeated one, and closes the gap", () => {
    const record = new ReplayRecord(TEAMS);
    const added = [1, 3, 4, 2, 3].map((index) => {
      const outcome = record.add(read(pass(index)), ANNOUNCED);
      return [index, outcome, record.contiguousIndex, record.latestIndex];
    });

    expect(added).toEqual([
      [1, "new", 1, 1],
      [3, "new", 1, 3],
      [4, "new", 1, 4],
      [2, "late", 4, 4],
      [3, "repeated", 4, 4],
    ]);
  });

  it("keeps the start of a period at the smaller index, announced once, when that one comes last", () => {
    const record = new ReplayRecord(TEAMS);

    record.add(read(matchEvent(2, { type: "PERIOD_START", team: "AWAY" })), ANNOUNCED);
    record.add(read(matchEvent(1, { type: "PERIOD_START" })), ANNOUNCED);

    expect(record.moments.map(({ index }) => index)).toEqual([1]);
    expect(record.announcements).toHaveLength(1);
  });

  it("changes the array of the key moments only when one of them changes", () => {
    const record = new ReplayRecord(TEAMS);
    record.add(read(goal(1)), ANNOUNCED);
    const before = record.moments;

    record.add(read(pass(2)), ANNOUNCED);
    const afterPass = record.moments;
    record.add(read(goal(3)), ANNOUNCED);

    expect(afterPass).toBe(before);
    expect(record.moments).not.toBe(before);
  });

  it("keeps the 6 events of largest index in order, with a late one in its place", () => {
    const record = new ReplayRecord(TEAMS);
    const latest = [1, 2, 4, 5, 6, 7, 8, 3].map((index) => {
      record.add(read(pass(index)), ANNOUNCED);
      return record.latestEvents.map((event) => event.index);
    });

    expect(latest.slice(4)).toEqual([
      [1, 2, 4, 5, 6],
      [1, 2, 4, 5, 6, 7],
      [2, 4, 5, 6, 7, 8],
      [3, 4, 5, 6, 7, 8],
    ]);
  });

  it("changes the array of the latest events only when one of them changes", () => {
    const record = new ReplayRecord(TEAMS);
    for (const index of [2, 3, 4, 5, 6, 7]) record.add(read(pass(index)), ANNOUNCED);
    const before = record.latestEvents;

    record.add(read(goal(7)), ANNOUNCED);
    const afterRepeated = record.latestEvents;
    record.add(read(pass(1)), ANNOUNCED);

    expect(afterRepeated).toBe(before);
    expect(record.latestEvents).toBe(before);
    expect(before.at(-1)?.type).toBe("PASS");
  });

  it("orders the clock by period before minute", () => {
    const record = new ReplayRecord(TEAMS);

    record.add(read(pass(1, { period: 1, minute: 47, second: 30 })), ANNOUNCED);
    record.add(read(pass(2, { period: 2, minute: 45, second: 3 })), ANNOUNCED);

    expect(record.clock).toEqual({ period: 2, minute: 45, second: 3 });
  });

  it("tells what the events up to an index told, by the same rules, whatever the order they came in", () => {
    const record = new ReplayRecord(TEAMS);
    const played = [
      matchEvent(1, { type: "PERIOD_START" }),
      goal(2, { minute: 10, second: 30 }),
      matchEvent(3, { type: "PERIOD_START", team: "AWAY" }),
      ...[4, 5, 6, 7, 8].map((index) => pass(index, { minute: 10, second: 20 })),
      goal(9, { minute: 12 }),
    ].map(read);
    for (const event of played.toReversed()) record.add(event, ANNOUNCED);

    const { clock, latestEvents, moments } = record.upTo(8);

    expect(clock).toEqual({ period: 1, minute: 10, second: 30 });
    expect(latestEvents.map(({ index }) => index)).toEqual([3, 4, 5, 6, 7, 8]);
    expect(moments.map(({ index }) => index)).toEqual([2, 1]);
    expect(record.moments.map(({ index }) => index)).toEqual([9, 2, 1]);
  });

  it("tells nothing up to an index with no event", () => {
    const record = new ReplayRecord(TEAMS);
    record.add(read(goal(2)), ANNOUNCED);

    expect(record.upTo(1)).toEqual({ clock: null, latestEvents: [], moments: [] });
  });
});

describe("isOver", () => {
  it.each([
    [null, false],
    ["PLAYING", false],
    ["PAUSED", false],
    ["COMPLETED", true],
    ["ENDED", true],
  ] as const)("of %s is %s", (state, over) => {
    expect(isOver(state)).toBe(over);
  });
});
