// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { FakeTimer } from "./fake-timer";
import { describeTimerContract } from "./timer-contract";

describeTimerContract("FakeTimer", () => {
  const timer = new FakeTimer();
  return { timer, elapse: (milliseconds) => timer.advance(milliseconds) };
});

describe("FakeTimer", () => {
  it("counts the waits that have not ended", async () => {
    const timer = new FakeTimer();
    const controller = new AbortController();
    const wait = timer.wait(1000, controller.signal);
    const aborted = timer.wait(5000, controller.signal);

    timer.advance(999);
    const before = timer.pending;
    timer.advance(1);
    await wait;
    const after = timer.pending;
    controller.abort();
    await aborted;

    expect([before, after, timer.pending]).toEqual([2, 1, 0]);
  });

  it("refuses to go backwards", () => {
    expect(() => new FakeTimer().advance(-1)).toThrow("FakeTimer cannot go backwards");
  });
});
