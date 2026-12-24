// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import type { Timer } from "../clock/timer";

const AN_HOUR = 3_600_000;

/**
 * Contract every `Timer` keeps; run it once against `FakeTimer` and once against each adapter. `elapse` makes the
 * time of the timer pass, when it does not pass by itself.
 */
export function describeTimerContract(
  name: string,
  createTimer: () => { readonly timer: Timer; readonly elapse: (milliseconds: number) => void },
): void {
  describe(`${name} as a Timer`, () => {
    it("ends the shorter wait before the longer one", async () => {
      const { timer, elapse } = createTimer();
      const { signal } = new AbortController();
      const ended: string[] = [];
      const waits = [
        timer.wait(20, signal).then(() => ended.push("longer")),
        timer.wait(1, signal).then(() => ended.push("shorter")),
      ];

      elapse(20);
      await Promise.all(waits);

      expect(ended).toEqual(["shorter", "longer"]);
    });

    it("ends the wait as soon as its signal aborts", async () => {
      const { timer } = createTimer();
      const controller = new AbortController();
      const wait = timer.wait(AN_HOUR, controller.signal);

      controller.abort();

      expect(await wait).toBeUndefined();
    });

    it("does not wait when the signal has already aborted", async () => {
      const { timer } = createTimer();

      expect(await timer.wait(AN_HOUR, AbortSignal.abort())).toBeUndefined();
    });
  });
}
