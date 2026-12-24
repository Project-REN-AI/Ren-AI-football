// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Goals } from "./catalog";

/** The goals of a Match, those of the penalty shootout aside, and absent until it starts. */
export interface Scoreboard extends Goals {
  readonly penaltyShootout?: Goals;
}

export function formatScoreboard({ home, away }: Goals): string {
  return `${home} x ${away}`;
}

function mostGoals(left: Goals, right: Goals): Goals {
  return { home: Math.max(left.home, right.home), away: Math.max(left.away, right.away) };
}

/**
 * The larger of each count of the two, with the penalty shootout when either one has it. The order of the two, and
 * merging the same one again, change nothing.
 */
export function mergeScoreboards(left: Scoreboard, right: Scoreboard): Scoreboard {
  const shootouts = [left.penaltyShootout, right.penaltyShootout].filter((goals) => goals !== undefined);
  return {
    ...mostGoals(left, right),
    ...(shootouts.length === 0 ? {} : { penaltyShootout: shootouts.reduce(mostGoals) }),
  };
}
