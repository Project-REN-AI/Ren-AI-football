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

export interface Match {
  readonly id: string;
  readonly season: string;
  readonly startsAt: string;
  readonly status: MatchStatus;
  readonly result?: MatchResult;
}

/** One page of a listing of the catalog: the `items` after skipping `offset`, at most `limit`, of `total`. */
export interface Page<Item> {
  readonly items: readonly Item[];
  readonly offset: number;
  readonly limit: number;
  readonly total: number;
}
