// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type {
  Card,
  EventPlayer,
  MatchEvent,
  MatchEventOf,
  MatchEventType,
  Period,
  ShotOutcome,
  Side,
} from "./match-event";

/** The name of each Team of the Match. */
export type TeamNamesBySide = Readonly<Record<Side, string>>;

/** One key moment of a Match; two events with the same `key` tell the same moment. */
export interface KeyMoment {
  readonly key: string;
  readonly index: number;
  readonly title: string;
  readonly when: string;
}

type Title<Type extends MatchEventType> = (event: MatchEventOf<Type>, teams: TeamNamesBySide) => string | null;

const PENALTY_SHOOTOUT: Period = 5;

export const PERIOD_LABEL: Readonly<Record<Period, string>> = {
  1: "1º tempo",
  2: "2º tempo",
  3: "1º tempo da prorrogação",
  4: "2º tempo da prorrogação",
  5: "Disputa de Pênaltis",
};

const OF_PERIOD: Readonly<Record<Period, string>> = {
  1: `do ${PERIOD_LABEL[1]}`,
  2: `do ${PERIOD_LABEL[2]}`,
  3: `do ${PERIOD_LABEL[3]}`,
  4: `do ${PERIOD_LABEL[4]}`,
  5: `da ${PERIOD_LABEL[5]}`,
};

const CARD_LABEL: Readonly<Record<Card, string>> = {
  YELLOW: "Cartão amarelo",
  SECOND_YELLOW: "Segundo cartão amarelo",
  RED: "Cartão vermelho",
};

const MISS_LABEL: Readonly<Record<Exclude<ShotOutcome, "GOAL">, string>> = {
  BLOCKED: "bloqueado",
  OFF_TARGET: "para fora",
  POST: "na trave",
  SAVED: "defendido",
  WAYWARD: "sem direção",
  SAVED_OFF_TARGET: "defendido, ia para fora",
  SAVED_TO_POST: "defendido na trave",
};

export function playerWithTeam(
  event: { readonly player: EventPlayer; readonly team: Side },
  teams: TeamNamesBySide,
): string {
  return `${event.player.name} (${teams[event.team]})`;
}

function shotTitle(event: MatchEventOf<"SHOT">, teams: TeamNamesBySide): string {
  const { outcome, type } = event.shot;
  const shooter = playerWithTeam(event, teams);
  if (event.period === PENALTY_SHOOTOUT) {
    return `Pênalti ${outcome === "GOAL" ? "convertido" : "perdido"} por ${shooter}`;
  }
  const by = type === "PENALTY" ? `de pênalti de ${shooter}` : `de ${shooter}`;
  return outcome === "GOAL" ? `Gol ${by}` : `Chute ${by}, ${MISS_LABEL[outcome]}`;
}

function cardTitle(
  card: Card | undefined,
  event: MatchEventOf<"FOUL_COMMITTED" | "BAD_BEHAVIOUR">,
  teams: TeamNamesBySide,
) {
  return card === undefined ? null : `${CARD_LABEL[card]} para ${playerWithTeam(event, teams)}`;
}

const TITLES: { readonly [Type in MatchEventType]?: Title<Type> } = {
  SHOT: shotTitle,
  FOUL_COMMITTED: (event, teams) => cardTitle(event.foulCommitted?.card, event, teams),
  BAD_BEHAVIOUR: (event, teams) => cardTitle(event.badBehaviour.card, event, teams),
  SUBSTITUTION: ({ player, substitution, team }, teams) =>
    `Substituição no ${teams[team]}: entra ${substitution.replacement.name}, sai ${player.name}`,
  OWN_GOAL_AGAINST: (event, teams) => `Gol contra de ${playerWithTeam(event, teams)}`,
  PERIOD_START: ({ period }) => `Início ${OF_PERIOD[period]}`,
  PERIOD_END: ({ period }) => `Fim ${OF_PERIOD[period]}`,
};

const ONCE_A_PERIOD: ReadonlySet<MatchEventType> = new Set(["PERIOD_START", "PERIOD_END"]);

/** A minute and a second of the clock of the Match, such as `07:05`. */
export function formatMatchTime({ minute, second }: { readonly minute: number; readonly second: number }): string {
  return `${String(minute).padStart(2, "0")}:${String(second).padStart(2, "0")}`;
}

/**
 * The key moment `event` tells, in Portuguese, or `null` when it tells none. The start of a period
 * has the same key for both Teams, and so has its end; of an own goal, only the event of the Team that scored it is a
 * key moment.
 */
export function keyMoment(event: MatchEvent, teams: TeamNamesBySide): KeyMoment | null {
  const titleOf = TITLES[event.type] as Title<MatchEventType> | undefined;
  const title = titleOf?.(event, teams) ?? null;
  if (title === null) return null;
  const { index, period, type } = event;
  return {
    key: ONCE_A_PERIOD.has(type) ? `${type}-${period}` : String(index),
    index,
    title,
    when: period === PENALTY_SHOOTOUT ? PERIOD_LABEL[period] : `${PERIOD_LABEL[period]}, ${formatMatchTime(event)}`,
  };
}
