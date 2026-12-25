// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { MatchEvent, MatchEventOf, MatchEventType, Period, Side } from "../domain/match-event";
import { type Replay, REPLAY_SPEEDS, type ReplayState } from "../domain/replay";
import type { Scoreboard } from "../domain/scoreboard";
import {
  ContractViolation,
  flag,
  ID,
  INSTANT,
  integer,
  list,
  number,
  oneOf,
  orNull,
  type Reader,
  record,
  text,
} from "../http/contract-reader";

const MAX_INT32 = 2_147_483_647;
const LAST_MILLISECOND_OF_DAY = 86_399_999;
const MAX_PAGE_ITEMS = 200;

type Shape = Readonly<Record<string, Reader<unknown>>>;

/** One message of the WebSocket of a Replay. */
export type ReplayMessage =
  | {
      readonly type: "SNAPSHOT";
      readonly state: ReplayState;
      readonly scoreboard: Scoreboard;
      readonly missingEvents: number;
    }
  | { readonly type: "EVENT"; readonly event: MatchEvent; readonly scoreboard: Scoreboard }
  | { readonly type: "STATE"; readonly state: ReplayState }
  | { readonly type: "GAP"; readonly missingEvents: number };

/** One page of the events of a Replay; `next` is where the next one starts, absent on the last. */
export interface MatchEventPage {
  readonly items: readonly MatchEvent[];
  readonly next?: number;
}

const id: Reader<string> = (value) => text(value, ID);
const instant: Reader<string> = (value) => text(value, INSTANT);
const name: Reader<string> = (value) => text(value);
const count: Reader<number> = (value) => integer(value, 0);
const positive: Reader<number> = (value) => integer(value, 1);
const eventIndex: Reader<number> = (value) => integer(value, 1, MAX_INT32);
const missingEvents: Reader<number> = (value) => integer(value, 0, MAX_INT32);
const coordinate: Reader<number> = (value) => number(value);
const boolean = oneOf(true, false);

function atLeastOne<Item>(item: Reader<Item>): Reader<Item[]> {
  return (value) => {
    const items = list(value, item);
    if (items.length === 0) throw new ContractViolation("empty array");
    return items;
  };
}

function details<Optionals extends Shape>(optionals: Optionals) {
  const read = record({}, optionals);
  return (value: unknown) => {
    const fields = read(value);
    if (Object.keys(fields).length === 0) throw new ContractViolation("empty details");
    return fields;
  };
}

const player = record({ name }, { id });
const location = record({ x: coordinate, y: coordinate }, { z: coordinate });
const freezeFrame = record(
  {
    visibleArea: (value) => list(value, location),
    players: (value) => list(value, record({ teammate: boolean, actor: boolean, keeper: boolean, location }, {})),
  },
  {},
);

const bodyPart = oneOf(
  "HEAD",
  "LEFT_FOOT",
  "RIGHT_FOOT",
  "LEFT_HAND",
  "RIGHT_HAND",
  "BOTH_HANDS",
  "CHEST",
  "KEEPER_ARM",
  "DROP_KICK",
  "NO_TOUCH",
  "OTHER",
);
const challengeOutcome = oneOf("LOST", "LOST_IN_PLAY", "LOST_OUT", "SUCCESS", "SUCCESS_IN_PLAY", "SUCCESS_OUT", "WON");
const card = oneOf("YELLOW", "SECOND_YELLOW", "RED");
const position = oneOf(
  "GOALKEEPER",
  "RIGHT_BACK",
  "RIGHT_CENTER_BACK",
  "CENTER_BACK",
  "LEFT_CENTER_BACK",
  "LEFT_BACK",
  "RIGHT_WING_BACK",
  "LEFT_WING_BACK",
  "RIGHT_DEFENSIVE_MIDFIELD",
  "CENTER_DEFENSIVE_MIDFIELD",
  "LEFT_DEFENSIVE_MIDFIELD",
  "RIGHT_MIDFIELD",
  "RIGHT_CENTER_MIDFIELD",
  "CENTER_MIDFIELD",
  "LEFT_CENTER_MIDFIELD",
  "LEFT_MIDFIELD",
  "RIGHT_WING",
  "RIGHT_ATTACKING_MIDFIELD",
  "CENTER_ATTACKING_MIDFIELD",
  "LEFT_ATTACKING_MIDFIELD",
  "LEFT_WING",
  "RIGHT_CENTER_FORWARD",
  "CENTER_FORWARD",
  "LEFT_CENTER_FORWARD",
  "SECONDARY_STRIKER",
);

const pass = record(
  { length: (value) => number(value, 0), angle: coordinate, height: oneOf("GROUND", "LOW", "HIGH") },
  {
    recipient: player,
    type: oneOf("CORNER", "FREE_KICK", "GOAL_KICK", "INTERCEPTION", "KICK_OFF", "RECOVERY", "THROW_IN"),
    bodyPart,
    technique: oneOf("INSWINGING", "OUTSWINGING", "STRAIGHT", "THROUGH_BALL"),
    outcome: oneOf("INCOMPLETE", "INJURY_CLEARANCE", "OUT", "OFFSIDE", "UNKNOWN"),
    backheel: flag,
    deflected: flag,
    miscommunication: flag,
    cross: flag,
    cutBack: flag,
    switch: flag,
    shotAssist: flag,
    goalAssist: flag,
    aerialWon: flag,
    counterpress: flag,
  },
);

const shot = record(
  {
    type: oneOf("CORNER", "FREE_KICK", "OPEN_PLAY", "PENALTY", "KICK_OFF"),
    outcome: oneOf("BLOCKED", "GOAL", "OFF_TARGET", "POST", "SAVED", "WAYWARD", "SAVED_OFF_TARGET", "SAVED_TO_POST"),
    technique: oneOf("BACKHEEL", "DIVING_HEADER", "HALF_VOLLEY", "LOB", "NORMAL", "OVERHEAD_KICK", "VOLLEY"),
    bodyPart,
  },
  {
    firstTime: flag,
    oneOnOne: flag,
    openGoal: flag,
    aerialWon: flag,
    deflected: flag,
    redirect: flag,
    followsDribble: flag,
    players: atLeastOne(record({ player, teammate: boolean, position, location }, {})),
  },
);

const goalkeeper = record(
  {
    action: oneOf(
      "COLLECTED",
      "GOAL_CONCEDED",
      "KEEPER_SWEEPER",
      "PENALTY_CONCEDED",
      "PENALTY_SAVED",
      "PENALTY_SAVED_TO_POST",
      "PUNCH",
      "SAVE",
      "SAVED_TO_POST",
      "SHOT_FACED",
      "SHOT_SAVED",
      "SHOT_SAVED_OFF_TARGET",
      "SHOT_SAVED_TO_POST",
      "SMOTHER",
    ),
  },
  {
    outcome: oneOf(
      "CLAIM",
      "CLEAR",
      "COLLECTED_TWICE",
      "FAIL",
      "IN_PLAY",
      "IN_PLAY_DANGER",
      "IN_PLAY_SAFE",
      "LOST",
      "LOST_IN_PLAY",
      "LOST_OUT",
      "NO_TOUCH",
      "PUNCHED_OUT",
      "SAVED_TWICE",
      "SUCCESS",
      "SUCCESS_IN_PLAY",
      "SUCCESS_OUT",
      "TOUCHED_IN",
      "TOUCHED_OUT",
      "WON",
    ),
    stance: oneOf("MOVING", "PRONE", "SET"),
    technique: oneOf("DIVING", "STANDING"),
    bodyPart,
  },
);

const tactics = record(
  {
    formation: eventIndex,
    lineup: atLeastOne(record({ player, jerseyNumber: (value) => integer(value, 0, MAX_INT32), position }, {})),
  },
  {},
);

function event<const Type extends MatchEventType, Required extends Shape, Optionals extends Shape>(
  type: Type,
  required: Required,
  optionals: Optionals,
) {
  return record(
    {
      replay: id,
      index: eventIndex,
      totalEvents: eventIndex,
      period: oneOf<Period>(1, 2, 3, 4, 5),
      periodTimeMs: (value: unknown) => integer(value, 0, LAST_MILLISECOND_OF_DAY),
      minute: (value: unknown) => integer(value, 0, MAX_INT32),
      second: (value: unknown) => integer(value, 0, 59),
      type: oneOf(type),
      team: oneOf<Side>("HOME", "AWAY"),
      ...required,
    },
    { player, location, freezeFrame, ...optionals },
  );
}

const placed = { player, location };

const EVENTS: { readonly [Type in MatchEventType]: Reader<MatchEventOf<Type>> } = {
  PASS: event("PASS", { ...placed, endLocation: location, pass }, {}),
  BALL_RECEIPT: event("BALL_RECEIPT", placed, { ballReceipt: record({ outcome: oneOf("INCOMPLETE") }, {}) }),
  CARRY: event("CARRY", { ...placed, endLocation: location }, {}),
  DRIBBLE: event(
    "DRIBBLE",
    {
      ...placed,
      dribble: record({ outcome: oneOf("COMPLETE", "INCOMPLETE") }, { nutmeg: flag, overrun: flag, noTouch: flag }),
    },
    {},
  ),
  DRIBBLED_PAST: event("DRIBBLED_PAST", placed, { dribbledPast: details({ counterpress: flag }) }),
  SHOT: event("SHOT", { ...placed, endLocation: location, shot }, {}),
  GOALKEEPER: event("GOALKEEPER", { player, goalkeeper }, { endLocation: location }),
  BLOCK: event("BLOCK", placed, {
    block: details({ deflection: flag, offensive: flag, saveBlock: flag, counterpress: flag }),
  }),
  INTERCEPTION: event(
    "INTERCEPTION",
    { ...placed, interception: record({ outcome: challengeOutcome }, { counterpress: flag }) },
    {},
  ),
  CLEARANCE: event("CLEARANCE", placed, { clearance: details({ bodyPart, aerialWon: flag }) }),
  BALL_RECOVERY: event("BALL_RECOVERY", placed, { ballRecovery: details({ offensive: flag, failed: flag }) }),
  DUEL: event(
    "DUEL",
    {
      ...placed,
      duel: record({ type: oneOf("AERIAL_LOST", "TACKLE") }, { outcome: challengeOutcome, counterpress: flag }),
    },
    {},
  ),
  FIFTY_FIFTY: event(
    "FIFTY_FIFTY",
    {
      ...placed,
      fiftyFifty: record(
        { outcome: oneOf("LOST", "WON", "SUCCESS_TO_TEAM", "SUCCESS_TO_OPPOSITION") },
        { counterpress: flag },
      ),
    },
    {},
  ),
  PRESSURE: event("PRESSURE", placed, { pressure: details({ counterpress: flag }) }),
  SHIELD: event("SHIELD", placed, {}),
  MISCONTROL: event("MISCONTROL", placed, { miscontrol: details({ aerialWon: flag }) }),
  DISPOSSESSED: event("DISPOSSESSED", placed, {}),
  ERROR: event("ERROR", placed, {}),
  FOUL_COMMITTED: event("FOUL_COMMITTED", placed, {
    foulCommitted: details({
      type: oneOf("SIX_SECONDS", "BACKPASS_PICK", "DANGEROUS_PLAY", "DIVE", "FOUL_OUT", "HANDBALL"),
      card,
      advantage: flag,
      penalty: flag,
      offensive: flag,
      counterpress: flag,
    }),
  }),
  FOUL_WON: event("FOUL_WON", placed, { foulWon: details({ defensive: flag, advantage: flag, penalty: flag }) }),
  OFFSIDE: event("OFFSIDE", placed, {}),
  BAD_BEHAVIOUR: event("BAD_BEHAVIOUR", { player, badBehaviour: record({ card }, {}) }, {}),
  OWN_GOAL_AGAINST: event("OWN_GOAL_AGAINST", placed, {}),
  OWN_GOAL_FOR: event("OWN_GOAL_FOR", {}, {}),
  SUBSTITUTION: event(
    "SUBSTITUTION",
    { player, substitution: record({ replacement: player }, { reason: oneOf("INJURY", "TACTICAL") }) },
    {},
  ),
  PLAYER_OFF: event("PLAYER_OFF", { player }, { playerOff: details({ permanent: flag }) }),
  PLAYER_ON: event("PLAYER_ON", { player }, {}),
  STARTING_XI: event("STARTING_XI", { tactics }, {}),
  TACTICAL_SHIFT: event("TACTICAL_SHIFT", { tactics }, {}),
  PERIOD_START: event("PERIOD_START", {}, { periodStart: details({ lateVideoStart: flag }) }),
  PERIOD_END: event("PERIOD_END", {}, { periodEnd: details({ earlyVideoEnd: flag, matchSuspended: flag }) }),
  INJURY_STOPPAGE: event("INJURY_STOPPAGE", {}, { injuryStoppage: details({ inChain: flag }) }),
  REFEREE_BALL_DROP: event("REFEREE_BALL_DROP", {}, {}),
  CAMERA_ON: event("CAMERA_ON", {}, {}),
  CAMERA_OFF: event("CAMERA_OFF", {}, {}),
};

function byType<T>(readers: Readonly<Record<string, Reader<T>>>): Reader<T> {
  return (value) => {
    const type = typeof value === "object" && value !== null && "type" in value ? value.type : undefined;
    const read = typeof type === "string" && Object.hasOwn(readers, type) ? readers[type] : undefined;
    if (read === undefined) throw new ContractViolation("unknown type");
    return read(value);
  };
}

const matchEvent: Reader<MatchEvent> = byType<MatchEvent>(EVENTS);

const state = oneOf("PLAYING", "PAUSED", "COMPLETED", "ENDED");
const goals = record({ home: count, away: count }, {});
const runningScore = record({ home: count, away: count }, { penaltyShootout: goals });

const replay: Reader<Replay> = record(
  {
    id,
    match: id,
    state,
    speed: oneOf(...REPLAY_SPEEDS),
    totalEvents: eventIndex,
    versions: record({ events: positive }, { freezeFrames: positive }),
    createdAt: instant,
    expiresAt: instant,
  },
  { hasFreezeFrames: boolean },
);

const replayability = record({ replayable: boolean }, {});

const scoreboard = record({ index: eventIndex, home: count, away: count }, { penaltyShootout: goals });

const matchEventPage = record(
  {
    items: (value) => {
      const items = list(value, matchEvent);
      if (items.length > MAX_PAGE_ITEMS) throw new ContractViolation("too many items");
      return items;
    },
  },
  { next: eventIndex },
);

const replayMessage = byType<ReplayMessage>({
  SNAPSHOT: record({ type: oneOf("SNAPSHOT"), state, scoreboard: runningScore, missingEvents }, {}),
  EVENT: record({ type: oneOf("EVENT"), event: matchEvent, scoreboard: runningScore }, {}),
  STATE: record({ type: oneOf("STATE"), state }, {}),
  GAP: record({ type: oneOf("GAP"), missingEvents }, {}),
});

/**
 * Readers of the JSON-decoded values of contracts/live, by the name of their schema: the typed value when it keeps
 * the contract, `null` when it breaks it.
 */
export const LIVE_BODIES = {
  MatchEvent: orNull(matchEvent),
  MatchEventPage: orNull(matchEventPage),
  Replay: orNull(replay),
  Replayability: orNull(replayability),
  ReplayMessage: orNull(replayMessage),
  Scoreboard: orNull(scoreboard),
} as const;
