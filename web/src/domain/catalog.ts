// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

export interface Competition {
  readonly id: string;
  readonly name: string;
  readonly area: string;
}

export interface Season {
  readonly id: string;
  readonly competition: string;
  readonly label: string;
  readonly startDate: string;
  readonly endDate: string;
  readonly updatedAt?: string;
}

export const MATCH_STATUSES = ["SCHEDULED", "IN_PLAY", "FINISHED", "POSTPONED", "CANCELLED"] as const;
export type MatchStatus = (typeof MATCH_STATUSES)[number];

export interface Goals {
  readonly home: number;
  readonly away: number;
}

export interface MatchResult {
  readonly regularTime: Goals;
  readonly extraTime?: Goals;
  readonly penalties?: Goals;
}

/** One Team of a Match: its id and the name it had when the Match starts. */
export interface MatchTeam {
  readonly id: string;
  readonly name: string;
}

export interface Match {
  readonly id: string;
  readonly season: string;
  readonly homeTeam: MatchTeam;
  readonly awayTeam: MatchTeam;
  readonly startsAt: string;
  readonly status: MatchStatus;
  readonly result?: MatchResult;
}

/** A Team with its current name, as a Season lists it. */
export interface TeamSummary {
  readonly id: string;
  readonly name: string;
}

/** One name of a Team with the period it was in force, from `since` to `until`, excluded; no `until` while current. */
export interface TeamName {
  readonly name: string;
  readonly since: string;
  readonly until?: string;
}

/** A Season a Team plays in: its id, the id of its Competition and its label. */
export interface TeamSeason {
  readonly id: string;
  readonly competition: string;
  readonly label: string;
}

/** A Team: its current name, every former one, the latest first, and its Seasons, the one that starts last first. */
export interface Team {
  readonly id: string;
  readonly name: TeamName;
  readonly formerNames: readonly Required<TeamName>[];
  readonly seasons: readonly TeamSeason[];
}

/** A Player; the date of birth, a calendar date, and the nationality are absent when the Data Provider omits them. */
export interface Player {
  readonly id: string;
  readonly name: string;
  readonly dateOfBirth?: string;
  readonly nationality?: string;
}

/** The Player of a Squad Membership: its id and its name. */
export interface SquadPlayer {
  readonly id: string;
  readonly name: string;
}

/** The link of a Player with a Team in a Season; no shirt number or position when the Data Provider omits them. */
export interface SquadMembership {
  readonly player: SquadPlayer;
  readonly shirtNumber?: number;
  readonly position?: string;
}

/** A Squad Membership seen from its Player: the Team, with its current name, and the Season; no shirt number or position when the Data Provider omits them. */
export interface PlayerSquadMembership {
  readonly team: TeamSummary;
  readonly season: TeamSeason;
  readonly shirtNumber?: number;
  readonly position?: string;
}

/** The most items a page of a listing of the catalog can hold. */
export const MAX_PAGE_LIMIT = 200;

/** One page of a listing of the catalog: the `items` after skipping `offset`, at most `limit`, of `total`. */
export interface Page<Item> {
  readonly items: readonly Item[];
  readonly offset: number;
  readonly limit: number;
  readonly total: number;
}
