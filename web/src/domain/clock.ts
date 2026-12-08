// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

/** Port through which the domain reads the current instant; each read is a fresh `Date` and never goes backwards. */
export interface Clock {
  now(): Date;
}
