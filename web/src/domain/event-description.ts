// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { keyMoment, playerWithTeam, type TeamNamesBySide } from "./key-moment";
import type { MatchEvent, MatchEventType, PitchLocation, Side } from "./match-event";
import { PITCH, sideOf } from "./pitch";

const LABEL: Readonly<Record<MatchEventType, string>> = {
  PASS: "Passe",
  BALL_RECEIPT: "Recepção",
  CARRY: "Condução",
  DRIBBLE: "Drible",
  DRIBBLED_PAST: "Drible sofrido",
  SHOT: "Chute",
  GOALKEEPER: "Ação de goleiro",
  BLOCK: "Bloqueio",
  INTERCEPTION: "Interceptação",
  CLEARANCE: "Corte",
  BALL_RECOVERY: "Recuperação de bola",
  DUEL: "Duelo",
  FIFTY_FIFTY: "Dividida",
  PRESSURE: "Pressão",
  SHIELD: "Proteção de bola",
  MISCONTROL: "Domínio errado",
  DISPOSSESSED: "Perda de bola",
  ERROR: "Erro",
  FOUL_COMMITTED: "Falta",
  FOUL_WON: "Falta sofrida",
  OFFSIDE: "Impedimento",
  BAD_BEHAVIOUR: "Conduta antidesportiva",
  OWN_GOAL_AGAINST: "Gol contra",
  OWN_GOAL_FOR: "Gol contra a favor",
  SUBSTITUTION: "Substituição",
  PLAYER_OFF: "Saída de campo",
  PLAYER_ON: "Volta a campo",
  STARTING_XI: "Escalação inicial",
  TACTICAL_SHIFT: "Mudança tática",
  PERIOD_START: "Início do período",
  PERIOD_END: "Fim do período",
  INJURY_STOPPAGE: "Paralisação por lesão",
  REFEREE_BALL_DROP: "Bola ao chão",
  CAMERA_ON: "Câmera ligada",
  CAMERA_OFF: "Câmera desligada",
};

const SUFFERED: ReadonlySet<MatchEventType> = new Set(["DRIBBLED_PAST", "FOUL_WON"]);
const OF_NO_TEAM: ReadonlySet<MatchEventType> = new Set([
  "INJURY_STOPPAGE",
  "REFEREE_BALL_DROP",
  "CAMERA_ON",
  "CAMERA_OFF",
]);

function labelOf({ player, team, type }: MatchEvent, teams: TeamNamesBySide): string {
  const label = LABEL[type];
  if (player !== undefined)
    return `${label} ${SUFFERED.has(type) ? "por" : "de"} ${playerWithTeam({ player, team }, teams)}`;
  return OF_NO_TEAM.has(type) ? label : `${label} (${teams[team]})`;
}

function third<Name>(value: number, size: number, [first, middle, last]: readonly [Name, Name, Name]): Name {
  if (value < size / 3) return first;
  return value <= (size * 2) / 3 ? middle : last;
}

function placeOf(location: PitchLocation | undefined): string {
  if (location === undefined) return "sem posição no campo";
  const depth = third(location.x, PITCH.length, ["no campo de defesa", "no meio-campo", "no ataque"]);
  const lane = third(location.y, PITCH.width, ["pela esquerda", "pelo centro", "pela direita"]);
  return `${depth}, ${lane}`;
}

/** What happened in `event` and where, in Portuguese; a place is relative to the Team that acts, and the text names that Team. */
export function describeEvent(event: MatchEvent, teams: TeamNamesBySide): string {
  const title = keyMoment(event, teams)?.title ?? labelOf(event, teams);
  const team = teams[event.team];
  const seenBy = event.location === undefined || title.includes(team) ? "" : ` (${team})`;
  return `${title}, ${placeOf(event.location)}${seenBy}`;
}

function countOf(players: number): string {
  if (players === 0) return "sem jogadores";
  return players === 1 ? "com 1 jogador" : `com ${players} jogadores`;
}

/** How many players of each Team the freeze frame of `event` shows, in Portuguese, or `null` without one. */
export function describeFreezeFrame({ freezeFrame, team }: MatchEvent, teams: TeamNamesBySide): string | null {
  if (freezeFrame === undefined) return null;
  const presenceOf = (side: Side) =>
    `${teams[side]} ${countOf(freezeFrame.players.filter((player) => sideOf(player, team) === side).length)}`;
  return `Quadro 360: ${presenceOf("HOME")} e ${presenceOf("AWAY")} na imagem`;
}
