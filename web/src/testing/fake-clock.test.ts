// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { describeClockContract } from "./clock-contract";
import { FakeClock } from "./fake-clock";

const KICKOFF = new Date("2026-12-08T20:00:00.000Z");

describeClockContract("FakeClock", () => new FakeClock(KICKOFF));

describe("FakeClock", () => {
  it("stands still at the instant it starts from", () => {
    const clock = new FakeClock(KICKOFF);

    expect(clock.now().toISOString()).toBe("2026-12-08T20:00:00.000Z");
    expect(clock.now().toISOString()).toBe("2026-12-08T20:00:00.000Z");
  });

  it("moves only when the test advances it", () => {
    const clock = new FakeClock(KICKOFF);

    clock.advance(45 * 60 * 1000);

    expect(clock.now().toISOString()).toBe("2026-12-08T20:45:00.000Z");
  });

  it("refuses to go backwards", () => {
    expect(() => new FakeClock(KICKOFF).advance(-1)).toThrow("FakeClock cannot go backwards");
  });

  it("is not moved by changing the instant it started from", () => {
    const start = new Date(KICKOFF);
    const clock = new FakeClock(start);

    start.setTime(0);

    expect(clock.now().toISOString()).toBe("2026-12-08T20:00:00.000Z");
  });
});
