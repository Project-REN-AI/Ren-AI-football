// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { keepingContract } from "./live-contract";

export const REPLAY_ID = "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9";

type Json = Readonly<Record<string, unknown>>;

const SPOT = { x: 108, y: 40 };
const GOAL_MOUTH = { x: 120, y: 38, z: 1 };
const VISIBLE_AREA = [
  { x: 80, y: 10 },
  { x: 118, y: 5 },
  { x: 120, y: 70 },
  { x: 85, y: 60 },
];

/** A Replay of `match` in contracts/live, playing, with the given overrides. */
export function replayBody(match: string, overrides: Json = {}): Json {
  return {
    id: REPLAY_ID,
    match,
    state: "PLAYING",
    speed: 1,
    totalEvents: 40,
    versions: { events: 1 },
    createdAt: "2026-12-23T18:30:00Z",
    expiresAt: "2026-12-24T18:30:00Z",
    ...overrides,
  };
}

/** An event of contracts/live that keeps the contract: a camera change in the first half, unless overridden. */
export function matchEvent(index: number, overrides: Json = {}): Json {
  const event = {
    replay: REPLAY_ID,
    index,
    totalEvents: 40,
    period: 1,
    periodTimeMs: index * 1000,
    minute: 0,
    second: index,
    type: "CAMERA_ON",
    team: "HOME",
    ...overrides,
  };
  return keepingContract("MatchEvent", event);
}

/** A player of a freeze frame, a teammate of who acts unless overridden. */
export function framePlayer(x: number, y: number, overrides: Json = {}): Json {
  return { teammate: true, actor: false, keeper: false, location: { x, y }, ...overrides };
}

/** The `freezeFrame` of an event, with a visible area of four corners unless another is given. */
export function freezeFrame(players: readonly Json[], visibleArea: readonly Json[] = VISIBLE_AREA): Json {
  return { freezeFrame: { visibleArea, players } };
}

export function pass(index: number, overrides: Json = {}): Json {
  return matchEvent(index, {
    type: "PASS",
    player: { name: "Nina Prado" },
    location: { x: 60, y: 40 },
    endLocation: { x: 70, y: 30 },
    pass: { length: 14, angle: -0.8, height: "GROUND" },
    ...overrides,
  });
}

export function carry(index: number, overrides: Json = {}): Json {
  return matchEvent(index, {
    type: "CARRY",
    player: { name: "Nina Prado" },
    location: { x: 70, y: 30 },
    endLocation: { x: 90, y: 35 },
    ...overrides,
  });
}

/** A shot of Lia Duarte in open play, saved, with the overrides of the event and of its details. */
export function shot(index: number, details: Json = {}, overrides: Json = {}): Json {
  return matchEvent(index, {
    type: "SHOT",
    player: { name: "Lia Duarte" },
    location: SPOT,
    endLocation: GOAL_MOUTH,
    shot: { type: "OPEN_PLAY", outcome: "SAVED", technique: "NORMAL", bodyPart: "LEFT_FOOT", ...details },
    ...overrides,
  });
}

export function goal(index: number, overrides: Json = {}): Json {
  return shot(index, { outcome: "GOAL" }, overrides);
}
