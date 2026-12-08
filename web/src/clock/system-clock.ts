// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Clock } from "../domain/clock";

/** `Clock` adapter that reads the platform clock. */
export class SystemClock implements Clock {
  now(): Date {
    return new Date();
  }
}
