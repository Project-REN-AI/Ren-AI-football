// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import type { Clock } from "../domain/clock";

/** Contract every `Clock` keeps; run it once against `FakeClock` and once against each adapter. */
export function describeClockContract(name: string, createClock: () => Clock): void {
  describe(`${name} as a Clock`, () => {
    it("reads a valid instant", () => {
      expect(Number.isNaN(createClock().now().getTime())).toBe(false);
    });

    it("never goes backwards between reads", () => {
      const clock = createClock();
      const first = clock.now().getTime();

      expect(clock.now().getTime()).toBeGreaterThanOrEqual(first);
    });

    it("hands out an instant the caller can change without moving the clock", () => {
      const clock = createClock();
      const read = clock.now();
      const before = read.getTime();
      read.setTime(0);

      expect(clock.now().getTime()).toBeGreaterThanOrEqual(before);
    });
  });
}
