// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { FreezeFrame, PitchLocation, Side } from "./match-event";

/** The size of the pitch, in the yards of a PitchLocation. */
export const PITCH = { length: 120, width: 80 } as const;

/** A point of the pitch as the screen draws it: the home Team attacks to the right and y goes down. */
export interface PitchPoint {
  readonly x: number;
  readonly y: number;
}

/** Where the screen draws `location`, seen by `team`: the Team of the event, even for a player of the other one. */
export function toPitchPoint({ x, y }: PitchLocation, team: Side): PitchPoint {
  return team === "HOME" ? { x, y } : { x: PITCH.length - x, y: PITCH.width - y };
}

/** The Team of a player of the freeze frame of an event of `team`. */
export function sideOf({ teammate }: FreezeFrame["players"][number], team: Side): Side {
  return teammate === (team === "HOME") ? "HOME" : "AWAY";
}
