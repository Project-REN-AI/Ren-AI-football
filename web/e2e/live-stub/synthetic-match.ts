// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import {
  carry,
  framePlayer,
  freezeFrame,
  goal,
  matchEvent,
  pass,
  replayBody,
  shot,
} from "../../src/testing/live-fixtures";

/** The Match of the catalog stub that has a Replay. */
export const MATCH_ID = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";

/** An event of the Replay and the Scoreboard up to it. */
export interface PlayedEvent {
  readonly event: Readonly<Record<string, unknown>>;
  readonly scoreboard: { readonly home: number; readonly away: number };
}

const GOAL_FRAME = freezeFrame([
  framePlayer(108, 40, { actor: true }),
  framePlayer(101, 27),
  framePlayer(97, 52),
  framePlayer(118, 41, { teammate: false, keeper: true }),
  framePlayer(111, 36, { teammate: false }),
]);
const CARD_FRAME = freezeFrame(
  [
    framePlayer(40, 20, { actor: true }),
    framePlayer(30, 34),
    framePlayer(42, 22, { teammate: false }),
    framePlayer(55, 12, { teammate: false }),
  ],
  [
    { x: 15, y: 2 },
    { x: 66, y: 2 },
    { x: 60, y: 48 },
    { x: 22, y: 48 },
  ],
);

type Overrides = Readonly<Record<string, unknown>>;
type Builder = (index: number, overrides: Overrides) => PlayedEvent["event"];

const AWAY = { team: "AWAY", player: { name: "Caio Telles" } };
const PLAYER = { player: { name: "Nina Prado" }, location: { x: 40, y: 20 } };

const card: Builder = (index, overrides) =>
  matchEvent(index, { type: "FOUL_COMMITTED", ...PLAYER, foulCommitted: { card: "YELLOW" }, ...overrides });
const substitution: Builder = (index, overrides) =>
  matchEvent(index, {
    type: "SUBSTITUTION",
    player: PLAYER.player,
    substitution: { replacement: { name: "Rita Lobo" }, reason: "TACTICAL" },
    ...overrides,
  });
const ownGoal: Builder = (index, overrides) => matchEvent(index, { type: "OWN_GOAL_AGAINST", ...PLAYER, ...overrides });
const missedShot: Builder = (index, overrides) => shot(index, { outcome: "OFF_TARGET" }, overrides);

const SCRIPT: readonly (readonly [Builder, Overrides, home: number, away: number])[] = [
  [matchEvent, { type: "PERIOD_START", minute: 0, second: 0 }, 0, 0],
  [matchEvent, { type: "PERIOD_START", team: "AWAY", minute: 0, second: 0 }, 0, 0],
  [pass, { minute: 0, second: 4 }, 0, 0],
  [carry, { minute: 3, second: 18 }, 0, 0],
  [goal, { minute: 12, second: 41, ...GOAL_FRAME }, 1, 0],
  [pass, { minute: 15, second: 2 }, 1, 0],
  [card, { ...AWAY, minute: 27, second: 30, ...CARD_FRAME }, 1, 0],
  [missedShot, { ...AWAY, minute: 38, second: 9 }, 1, 0],
  [matchEvent, { type: "PERIOD_END", minute: 46, second: 0 }, 1, 0],
  [matchEvent, { type: "PERIOD_END", team: "AWAY", minute: 46, second: 0 }, 1, 0],
  [matchEvent, { type: "PERIOD_START", period: 2, minute: 45, second: 0 }, 1, 0],
  [matchEvent, { type: "PERIOD_START", period: 2, team: "AWAY", minute: 45, second: 0 }, 1, 0],
  [substitution, { period: 2, minute: 61, second: 12 }, 1, 0],
  [ownGoal, { period: 2, minute: 74, second: 55 }, 1, 0],
  [matchEvent, { type: "OWN_GOAL_FOR", period: 2, team: "AWAY", minute: 74, second: 55 }, 1, 1],
  [matchEvent, { type: "PERIOD_END", period: 2, minute: 93, second: 20 }, 1, 1],
  [matchEvent, { type: "PERIOD_END", period: 2, team: "AWAY", minute: 93, second: 20 }, 1, 1],
];

/** The events of a short Match made up for the project, in order, from index 1. */
export const SYNTHETIC_MATCH: readonly PlayedEvent[] = SCRIPT.map(([build, overrides, home, away], position) => ({
  event: build(position + 1, { totalEvents: SCRIPT.length, ...overrides }),
  scoreboard: { home, away },
}));

/** The Replay of the synthetic Match in contracts/live. */
export function syntheticReplay(state: "PAUSED" | "PLAYING") {
  return replayBody(MATCH_ID, {
    state,
    totalEvents: SYNTHETIC_MATCH.length,
    versions: { events: 1, freezeFrames: 1 },
    hasFreezeFrames: true,
  });
}
