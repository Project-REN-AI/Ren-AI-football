// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { sideOf, toPitchPoint } from "./pitch";

describe("toPitchPoint", () => {
  it.each([
    ["HOME", { x: 30, y: 10 }, { x: 30, y: 10 }],
    ["AWAY", { x: 30, y: 10 }, { x: 90, y: 70 }],
    ["HOME", { x: 0, y: 0 }, { x: 0, y: 0 }],
    ["AWAY", { x: 0, y: 0 }, { x: 120, y: 80 }],
    ["HOME", { x: 120, y: 80 }, { x: 120, y: 80 }],
    ["AWAY", { x: 120, y: 80 }, { x: 0, y: 0 }],
    ["AWAY", { x: 120, y: 0 }, { x: 0, y: 80 }],
    ["HOME", { x: 60, y: 40 }, { x: 60, y: 40 }],
    ["AWAY", { x: 60, y: 40 }, { x: 60, y: 40 }],
  ] as const)("draws what %s sees at %o at %o", (team, location, point) => {
    expect(toPitchPoint(location, team)).toEqual(point);
  });

  it("leaves the height of the ball out", () => {
    expect(toPitchPoint({ x: 120, y: 38, z: 1 }, "HOME")).toEqual({ x: 120, y: 38 });
  });
});

describe("sideOf", () => {
  it.each([
    ["HOME", true, "HOME"],
    ["HOME", false, "AWAY"],
    ["AWAY", true, "AWAY"],
    ["AWAY", false, "HOME"],
  ] as const)("in an event of %s, a player whose teammate is %s is of %s", (team, teammate, side) => {
    const player = { teammate, actor: false, keeper: false, location: { x: 1, y: 2 } };

    expect(sideOf(player, team)).toBe(side);
  });
});
