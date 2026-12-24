// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { LIVE_BODIES } from "../live/live-body";
import { goal, matchEvent, pass } from "../testing/live-fixtures";
import type { MatchEvent } from "./match-event";
import { ReplayRecord } from "./replay";

const TEAMS = { HOME: "Aurora", AWAY: "Boreal" };
const ANNOUNCED = { announce: true };

function read(body: unknown): MatchEvent {
  const event = LIVE_BODIES.MatchEvent(body);
  if (event === null) throw new Error("not a MatchEvent");
  return event;
}

describe("ReplayRecord", () => {
  it("is empty before the first event", () => {
    const { clock, contiguousIndex, latestIndex, moments, announcements } = new ReplayRecord(TEAMS);

    expect({ clock, contiguousIndex, latestIndex, moments, announcements }).toEqual({
      clock: null,
      contiguousIndex: 0,
      latestIndex: 0,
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

  it("orders the clock by period before minute", () => {
    const record = new ReplayRecord(TEAMS);

    record.add(read(pass(1, { period: 1, minute: 47, second: 30 })), ANNOUNCED);
    record.add(read(pass(2, { period: 2, minute: 45, second: 3 })), ANNOUNCED);

    expect(record.clock).toEqual({ period: 2, minute: 45, second: 3 });
  });
});
