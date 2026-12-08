// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Clock } from "../domain/clock";

/** In-memory `Clock` that stands still at `start` until the test calls `advance`. */
export class FakeClock implements Clock {
  #epochMilliseconds: number;

  constructor(start: Date) {
    this.#epochMilliseconds = start.getTime();
  }

  now(): Date {
    return new Date(this.#epochMilliseconds);
  }

  advance(milliseconds: number): void {
    if (milliseconds < 0) throw new RangeError("FakeClock cannot go backwards");
    this.#epochMilliseconds += milliseconds;
  }
}
