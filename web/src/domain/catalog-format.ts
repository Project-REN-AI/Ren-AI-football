// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Goals, MatchResult, MatchStatus } from "./catalog";

const BRASILIA = new Intl.DateTimeFormat("pt-BR", {
  timeZone: "America/Sao_Paulo",
  day: "2-digit",
  month: "2-digit",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});

/** An ISO 8601 instant as day, month, year, hour and minute in Brasília time, such as `15/08/2025 16:00`. */
export function formatInstant(instant: string): string {
  const parts = Object.fromEntries(BRASILIA.formatToParts(new Date(instant)).map(({ type, value }) => [type, value]));
  return `${parts["day"]}/${parts["month"]}/${parts["year"]} ${parts["hour"]}:${parts["minute"]}`;
}

/** An ISO 8601 calendar date, such as `2025-08-15`, as `15/08/2025`; a date has no time zone to convert. */
export function formatCalendarDate(date: string): string {
  const [year, month, day] = date.split("-");
  return `${day}/${month}/${year}`;
}

export const MATCH_STATUS_LABEL: Readonly<Record<MatchStatus, string>> = {
  SCHEDULED: "Agendada",
  IN_PLAY: "Em andamento",
  FINISHED: "Encerrada",
  POSTPONED: "Adiada",
  CANCELLED: "Cancelada",
};

function goals({ home, away }: Goals): string {
  return `${home} x ${away}`;
}

/**
 * The MatchResult as the goals of the Match, extra time included, such as `2 x 1 (prorrogação)`, followed by the
 * shoot-out when there was one, such as `1 x 1 (4 x 3 nos pênaltis)`.
 */
export function formatMatchResult({ regularTime, extraTime, penalties }: MatchResult): string {
  const total = goals({
    home: regularTime.home + (extraTime?.home ?? 0),
    away: regularTime.away + (extraTime?.away ?? 0),
  });
  if (penalties !== undefined) return `${total} (${goals(penalties)} nos pênaltis)`;
  return extraTime === undefined ? total : `${total} (prorrogação)`;
}
