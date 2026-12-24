// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { LIVE_BODIES } from "../live/live-body";
import { framePlayer, freezeFrame, goal, matchEvent, pass, shot } from "../testing/live-fixtures";
import { describeEvent, describeFreezeFrame } from "./event-description";
import type { MatchEvent, MatchEventType } from "./match-event";

const TEAMS = { HOME: "Aurora", AWAY: "Boreal" };
const PLAYER = { name: "Nina Prado" };
const PLACED = { player: PLAYER, location: { x: 60, y: 40 } };
const TACTICS = {
  tactics: { formation: 433, lineup: [{ player: PLAYER, jerseyNumber: 8, position: "CENTER_MIDFIELD" }] },
};
const WHO = "Nina Prado (Boreal)";
const CENTRE = "no meio-campo, pelo centro";
const NOWHERE = "sem posição no campo";

const DESCRIPTIONS: Readonly<Record<MatchEventType, readonly [fields: object, text: string]>> = {
  PASS: [{ ...pass(1), ...PLACED }, `Passe de ${WHO}, ${CENTRE}`],
  BALL_RECEIPT: [PLACED, `Recepção de ${WHO}, ${CENTRE}`],
  CARRY: [{ ...PLACED, endLocation: { x: 70, y: 40 } }, `Condução de ${WHO}, ${CENTRE}`],
  DRIBBLE: [{ ...PLACED, dribble: { outcome: "COMPLETE" } }, `Drible de ${WHO}, ${CENTRE}`],
  DRIBBLED_PAST: [PLACED, `Drible sofrido por ${WHO}, ${CENTRE}`],
  SHOT: [{ ...shot(1), ...PLACED }, `Chute de ${WHO}, defendido, ${CENTRE}`],
  GOALKEEPER: [{ player: PLAYER, goalkeeper: { action: "PUNCH" } }, `Ação de goleiro de ${WHO}, ${NOWHERE}`],
  BLOCK: [PLACED, `Bloqueio de ${WHO}, ${CENTRE}`],
  INTERCEPTION: [{ ...PLACED, interception: { outcome: "WON" } }, `Interceptação de ${WHO}, ${CENTRE}`],
  CLEARANCE: [PLACED, `Corte de ${WHO}, ${CENTRE}`],
  BALL_RECOVERY: [PLACED, `Recuperação de bola de ${WHO}, ${CENTRE}`],
  DUEL: [{ ...PLACED, duel: { type: "TACKLE" } }, `Duelo de ${WHO}, ${CENTRE}`],
  FIFTY_FIFTY: [{ ...PLACED, fiftyFifty: { outcome: "WON" } }, `Dividida de ${WHO}, ${CENTRE}`],
  PRESSURE: [PLACED, `Pressão de ${WHO}, ${CENTRE}`],
  SHIELD: [PLACED, `Proteção de bola de ${WHO}, ${CENTRE}`],
  MISCONTROL: [PLACED, `Domínio errado de ${WHO}, ${CENTRE}`],
  DISPOSSESSED: [PLACED, `Perda de bola de ${WHO}, ${CENTRE}`],
  ERROR: [PLACED, `Erro de ${WHO}, ${CENTRE}`],
  FOUL_COMMITTED: [PLACED, `Falta de ${WHO}, ${CENTRE}`],
  FOUL_WON: [PLACED, `Falta sofrida por ${WHO}, ${CENTRE}`],
  OFFSIDE: [PLACED, `Impedimento de ${WHO}, ${CENTRE}`],
  BAD_BEHAVIOUR: [{ player: PLAYER, badBehaviour: { card: "RED" } }, `Cartão vermelho para ${WHO}, ${NOWHERE}`],
  OWN_GOAL_AGAINST: [PLACED, `Gol contra de ${WHO}, ${CENTRE}`],
  OWN_GOAL_FOR: [{}, `Gol contra a favor (Boreal), ${NOWHERE}`],
  SUBSTITUTION: [
    { player: PLAYER, substitution: { replacement: { name: "Rita Lobo" } } },
    `Substituição no Boreal: entra Rita Lobo, sai Nina Prado, ${NOWHERE}`,
  ],
  PLAYER_OFF: [{ player: PLAYER }, `Saída de campo de ${WHO}, ${NOWHERE}`],
  PLAYER_ON: [{ player: PLAYER }, `Volta a campo de ${WHO}, ${NOWHERE}`],
  STARTING_XI: [TACTICS, `Escalação inicial (Boreal), ${NOWHERE}`],
  TACTICAL_SHIFT: [TACTICS, `Mudança tática (Boreal), ${NOWHERE}`],
  PERIOD_START: [{}, `Início do 1º tempo, ${NOWHERE}`],
  PERIOD_END: [{}, `Fim do 1º tempo, ${NOWHERE}`],
  INJURY_STOPPAGE: [{}, `Paralisação por lesão, ${NOWHERE}`],
  REFEREE_BALL_DROP: [{}, `Bola ao chão, ${NOWHERE}`],
  CAMERA_ON: [{}, `Câmera ligada, ${NOWHERE}`],
  CAMERA_OFF: [{}, `Câmera desligada, ${NOWHERE}`],
};

function read(body: unknown): MatchEvent {
  const event = LIVE_BODIES.MatchEvent(body);
  if (event === null) throw new Error("not a MatchEvent");
  return event;
}

describe("describeEvent", () => {
  it.each(Object.entries(DESCRIPTIONS))("tells %s", (type, [fields, text]) => {
    expect(describeEvent(read(matchEvent(7, { ...fields, index: 7, type, team: "AWAY" })), TEAMS)).toBe(text);
  });

  it.each(["HOME", "AWAY"])("places what %s does as that Team sees the pitch", (team) => {
    const places = [
      [0, 0],
      [39.9, 26],
      [40, 27],
      [80, 53],
      [80.1, 54],
      [120, 80],
    ].map(([x, y]) => describeEvent(read(pass(7, { team, location: { x, y } })), TEAMS).split("), ")[1]);

    expect(places).toEqual([
      "no campo de defesa, pela esquerda",
      "no campo de defesa, pela esquerda",
      "no meio-campo, pelo centro",
      "no meio-campo, pelo centro",
      "no ataque, pela direita",
      "no ataque, pela direita",
    ]);
  });
});

describe("describeEvent, on an event of no Team", () => {
  it.each([
    ["REFEREE_BALL_DROP", "Bola ao chão, no ataque, pela esquerda (Boreal)"],
    ["PERIOD_START", "Início do 1º tempo, no ataque, pela esquerda (Boreal)"],
  ])("tells whose attack the place of %s is", (type, text) => {
    const event = matchEvent(7, { type, team: "AWAY", location: { x: 100, y: 10 } });

    expect(describeEvent(read(event), TEAMS)).toBe(text);
  });
});

describe("describeFreezeFrame", () => {
  const mate = framePlayer(100, 40);
  const rival = framePlayer(110, 40, { teammate: false });

  it.each([
    ["HOME", [], "Quadro 360: Aurora sem jogadores e Boreal sem jogadores na imagem"],
    ["HOME", [mate, mate, mate, rival], "Quadro 360: Aurora com 3 jogadores e Boreal com 1 jogador na imagem"],
    ["AWAY", [mate, mate, mate, rival], "Quadro 360: Aurora com 1 jogador e Boreal com 3 jogadores na imagem"],
  ])("counts the players of each Team in an event of %s", (team, players, text) => {
    expect(describeFreezeFrame(read(goal(7, { team, ...freezeFrame(players) })), TEAMS)).toBe(text);
  });

  it("tells nothing without a freeze frame", () => {
    expect(describeFreezeFrame(read(goal(7)), TEAMS)).toBeNull();
  });
});
