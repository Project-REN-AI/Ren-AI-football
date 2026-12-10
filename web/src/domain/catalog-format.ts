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

const BRASILIA_DAY = new Intl.DateTimeFormat("pt-BR", {
  timeZone: "America/Sao_Paulo",
  day: "2-digit",
  month: "2-digit",
  year: "numeric",
});

/** The day of an ISO 8601 instant in Brasília time, such as `10/01/2026`. */
export function formatInstantDate(instant: string): string {
  return BRASILIA_DAY.format(new Date(instant));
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
 * The MatchResult as the Data Provider reports it: the goals of regular time, followed by those of extra time and of
 * the shoot-out when the Match had them, such as `1 x 1 (prorrogação 0 x 0, pênaltis 4 x 3)`.
 */
export function formatMatchResult({ regularTime, extraTime, penalties }: MatchResult): string {
  const after = [
    ...(extraTime === undefined ? [] : [`prorrogação ${goals(extraTime)}`]),
    ...(penalties === undefined ? [] : [`pênaltis ${goals(penalties)}`]),
  ];
  return after.length === 0 ? goals(regularTime) : `${goals(regularTime)} (${after.join(", ")})`;
}
