// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import {
  formatCalendarDate,
  formatInstant,
  formatInstantDate,
  formatMatchResult,
  MATCH_STATUS_LABEL,
} from "./catalog-format";

describe("formatInstant", () => {
  it.each([
    ["2025-08-15T19:00:00Z", "15/08/2025 16:00"],
    ["2026-01-01T02:30:00Z", "31/12/2025 23:30"],
    ["2026-12-09T03:12:45.123Z", "09/12/2026 00:12"],
  ])("shows %s in Brasília time as %s", (instant, shown) => {
    expect(formatInstant(instant)).toBe(shown);
  });
});

describe("formatInstantDate", () => {
  it.each([
    ["2026-01-10T03:00:00Z", "10/01/2026"],
    ["2026-01-01T02:30:00Z", "31/12/2025"],
  ])("shows the day of %s in Brasília time as %s", (instant, shown) => {
    expect(formatInstantDate(instant)).toBe(shown);
  });
});

describe("formatCalendarDate", () => {
  it.each([
    ["2025-08-15", "15/08/2025"],
    ["2026-01-01", "01/01/2026"],
  ])("shows the date %s as %s, whatever the time zone", (date, shown) => {
    expect(formatCalendarDate(date)).toBe(shown);
  });
});

describe("MATCH_STATUS_LABEL", () => {
  it("names each MatchStatus in the words of Ren Football", () => {
    expect(MATCH_STATUS_LABEL).toEqual({
      SCHEDULED: "Agendada",
      IN_PLAY: "Em andamento",
      FINISHED: "Encerrada",
      POSTPONED: "Adiada",
      CANCELLED: "Cancelada",
    });
  });
});

describe("formatMatchResult", () => {
  it("shows the goals of regular time", () => {
    expect(formatMatchResult({ regularTime: { home: 4, away: 2 } })).toBe("4 x 2");
  });

  it("adds the goals of extra time as the Data Provider reports them", () => {
    expect(formatMatchResult({ regularTime: { home: 1, away: 1 }, extraTime: { home: 1, away: 0 } })).toBe(
      "1 x 1 (prorrogação 1 x 0)",
    );
  });

  it("adds the shoot-out after extra time", () => {
    expect(
      formatMatchResult({
        regularTime: { home: 1, away: 1 },
        extraTime: { home: 0, away: 0 },
        penalties: { home: 4, away: 3 },
      }),
    ).toBe("1 x 1 (prorrogação 0 x 0, pênaltis 4 x 3)");
  });

  it("shows the shoot-out of a Match without extra time", () => {
    expect(formatMatchResult({ regularTime: { home: 0, away: 0 }, penalties: { home: 5, away: 6 } })).toBe(
      "0 x 0 (pênaltis 5 x 6)",
    );
  });
});
