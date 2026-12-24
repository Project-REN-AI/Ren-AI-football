// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

/** Port through which the code waits. */
export interface Timer {
  /** Resolves after `milliseconds`, or as soon as `signal` aborts, and leaves nothing pending in either case. */
  wait(milliseconds: number, signal: AbortSignal): Promise<void>;
}

/** `Timer` adapter over the timers of the platform. */
export class SystemTimer implements Timer {
  wait(milliseconds: number, signal: AbortSignal): Promise<void> {
    return new Promise((resolve) => {
      if (signal.aborted) {
        resolve();
        return;
      }
      const done = () => {
        clearTimeout(timeout);
        signal.removeEventListener("abort", done);
        resolve();
      };
      const timeout = setTimeout(done, milliseconds);
      signal.addEventListener("abort", done);
    });
  }
}
