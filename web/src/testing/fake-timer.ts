// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Timer } from "../clock/timer";

interface Wait {
  readonly due: number;
  readonly end: () => void;
}

/** In-memory `Timer` whose time only passes when the test calls `advance`. */
export class FakeTimer implements Timer {
  readonly #waits = new Set<Wait>();
  #now = 0;

  /** How many waits have not ended. */
  get pending(): number {
    return this.#waits.size;
  }

  wait(milliseconds: number, signal: AbortSignal): Promise<void> {
    return new Promise((resolve) => {
      if (signal.aborted) {
        resolve();
        return;
      }
      const wait: Wait = {
        due: this.#now + milliseconds,
        end: () => {
          this.#waits.delete(wait);
          signal.removeEventListener("abort", wait.end);
          resolve();
        },
      };
      this.#waits.add(wait);
      signal.addEventListener("abort", wait.end);
    });
  }

  advance(milliseconds: number): void {
    if (milliseconds < 0) throw new RangeError("FakeTimer cannot go backwards");
    this.#now += milliseconds;
    const due = [...this.#waits].filter((wait) => wait.due <= this.#now);
    for (const wait of due.toSorted((left, right) => left.due - right.due)) wait.end();
  }
}
