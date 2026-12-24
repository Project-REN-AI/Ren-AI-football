// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { formatScoreboard, mergeScoreboards, type Scoreboard } from "./scoreboard";

describe("formatScoreboard", () => {
  it("shows home goals before away goals", () => {
    expect(formatScoreboard({ home: 2, away: 1 })).toBe("2 x 1");
  });
});

describe("mergeScoreboards", () => {
  const goals = { home: 1, away: 3 };
  const shootout: Scoreboard = { home: 3, away: 3, penaltyShootout: { home: 1, away: 0 } };

  it.each<[string, Scoreboard, Scoreboard, Scoreboard]>([
    ["each count at its largest", goals, { home: 2, away: 0 }, { home: 2, away: 3 }],
    ["the shootout only one has", goals, shootout, shootout],
    [
      "the shootout both have, at its largest",
      shootout,
      { ...shootout, penaltyShootout: { home: 0, away: 2 } },
      { home: 3, away: 3, penaltyShootout: { home: 1, away: 2 } },
    ],
    ["no shootout when none has it", goals, goals, goals],
  ])("keeps %s, in any order", (_what, left, right, merged) => {
    expect(mergeScoreboards(left, right)).toEqual(merged);
    expect(mergeScoreboards(right, left)).toEqual(merged);
  });
});
