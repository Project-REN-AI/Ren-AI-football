// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

/** The Team of an event. */
export type Side = "HOME" | "AWAY";

/** 1 and 2 are the halves, 3 and 4 the extra time and 5 the penalty shootout. */
export type Period = 1 | 2 | 3 | 4 | 5;

export type Card = "YELLOW" | "SECOND_YELLOW" | "RED";

export type ShotOutcome =
  "BLOCKED" | "GOAL" | "OFF_TARGET" | "POST" | "SAVED" | "WAYWARD" | "SAVED_OFF_TARGET" | "SAVED_TO_POST";

export type ShotType = "CORNER" | "FREE_KICK" | "OPEN_PLAY" | "PENALTY" | "KICK_OFF";

/** A player by name, and by the id of the catalog when it knows them. */
export interface EventPlayer {
  readonly id?: string;
  readonly name: string;
}

/** A point of the pitch, in yards, seen by the Team that acts: x from 0, its own goal line, to 120, and y from 0, its left, to 80. */
export interface PitchLocation {
  readonly x: number;
  readonly y: number;
  readonly z?: number;
}

/** What the camera saw at the instant of an event: the corners of the visible area and the players in it. */
export interface FreezeFrame {
  readonly visibleArea: readonly PitchLocation[];
  readonly players: readonly {
    readonly teammate: boolean;
    readonly actor: boolean;
    readonly keeper: boolean;
    readonly location: PitchLocation;
  }[];
}

interface EventBase<Type extends string> {
  readonly replay: string;
  readonly index: number;
  readonly totalEvents: number;
  readonly period: Period;
  readonly periodTimeMs: number;
  readonly minute: number;
  readonly second: number;
  readonly type: Type;
  readonly team: Side;
  readonly player?: EventPlayer;
  readonly location?: PitchLocation;
  readonly endLocation?: PitchLocation;
  readonly freezeFrame?: FreezeFrame;
}

interface PlayerEvent<Type extends string> extends EventBase<Type> {
  readonly player: EventPlayer;
}

interface Shot extends PlayerEvent<"SHOT"> {
  readonly shot: { readonly type: ShotType; readonly outcome: ShotOutcome };
}

interface FoulCommitted extends PlayerEvent<"FOUL_COMMITTED"> {
  readonly foulCommitted?: { readonly card?: Card };
}

interface BadBehaviour extends PlayerEvent<"BAD_BEHAVIOUR"> {
  readonly badBehaviour: { readonly card: Card };
}

interface Substitution extends PlayerEvent<"SUBSTITUTION"> {
  readonly substitution: { readonly replacement: EventPlayer };
}

type OtherType =
  | "PASS"
  | "BALL_RECEIPT"
  | "CARRY"
  | "DRIBBLE"
  | "DRIBBLED_PAST"
  | "GOALKEEPER"
  | "BLOCK"
  | "INTERCEPTION"
  | "CLEARANCE"
  | "BALL_RECOVERY"
  | "DUEL"
  | "FIFTY_FIFTY"
  | "PRESSURE"
  | "SHIELD"
  | "MISCONTROL"
  | "DISPOSSESSED"
  | "ERROR"
  | "FOUL_WON"
  | "OFFSIDE"
  | "OWN_GOAL_FOR"
  | "PLAYER_OFF"
  | "PLAYER_ON"
  | "STARTING_XI"
  | "TACTICAL_SHIFT"
  | "PERIOD_START"
  | "PERIOD_END"
  | "INJURY_STOPPAGE"
  | "REFEREE_BALL_DROP"
  | "CAMERA_ON"
  | "CAMERA_OFF";

type OtherEvent = { readonly [Type in OtherType]: EventBase<Type> }[OtherType];

/** One thing that happened in a Match, as a Replay publishes it. */
export type MatchEvent =
  Shot | FoulCommitted | BadBehaviour | Substitution | PlayerEvent<"OWN_GOAL_AGAINST"> | OtherEvent;

export type MatchEventType = MatchEvent["type"];

/** The MatchEvent of one type. */
export type MatchEventOf<Type extends MatchEventType> = Extract<MatchEvent, { readonly type: Type }>;
