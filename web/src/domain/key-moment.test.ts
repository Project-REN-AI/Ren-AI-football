// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { LIVE_BODIES } from "../live/live-body";
import { matchEvent, pass, shot } from "../testing/live-fixtures";
import { formatMatchTime, keyMoment } from "./key-moment";

const TEAMS = { HOME: "Aurora", AWAY: "Boreal" };
const PLAYER = { name: "Nina Prado" };
const PLACED = { player: PLAYER, location: { x: 30, y: 20 } };

function momentOf(body: unknown) {
  const event = LIVE_BODIES.MatchEvent(body);
  if (event === null) throw new Error("not a MatchEvent");
  return keyMoment(event, TEAMS);
}

describe("keyMoment", () => {
  it.each([
    ["GOAL", "Gol de Lia Duarte (Aurora)"],
    ["SAVED", "Chute de Lia Duarte (Aurora), defendido"],
    ["OFF_TARGET", "Chute de Lia Duarte (Aurora), para fora"],
    ["POST", "Chute de Lia Duarte (Aurora), na trave"],
    ["BLOCKED", "Chute de Lia Duarte (Aurora), bloqueado"],
    ["WAYWARD", "Chute de Lia Duarte (Aurora), sem direção"],
    ["SAVED_OFF_TARGET", "Chute de Lia Duarte (Aurora), defendido, ia para fora"],
    ["SAVED_TO_POST", "Chute de Lia Duarte (Aurora), defendido na trave"],
  ])("tells a shot that ends in %s", (outcome, title) => {
    expect(momentOf(shot(7, { outcome }))?.title).toBe(title);
  });

  it.each([
    [1, "GOAL", "Gol de pênalti de Lia Duarte (Aurora)"],
    [1, "SAVED", "Chute de pênalti de Lia Duarte (Aurora), defendido"],
    [5, "GOAL", "Pênalti convertido por Lia Duarte (Aurora)"],
    [5, "SAVED", "Pênalti perdido por Lia Duarte (Aurora)"],
  ])("tells a penalty of period %i that ends in %s", (period, outcome, title) => {
    expect(momentOf(shot(7, { type: "PENALTY", outcome }, { period }))?.title).toBe(title);
  });

  it.each([
    ["YELLOW", "Cartão amarelo para Nina Prado (Boreal)"],
    ["SECOND_YELLOW", "Segundo cartão amarelo para Nina Prado (Boreal)"],
    ["RED", "Cartão vermelho para Nina Prado (Boreal)"],
  ])("tells a %s card, for a foul or for bad behaviour", (card, title) => {
    const foul = matchEvent(7, { type: "FOUL_COMMITTED", team: "AWAY", ...PLACED, foulCommitted: { card } });
    const behaviour = matchEvent(7, { type: "BAD_BEHAVIOUR", team: "AWAY", player: PLAYER, badBehaviour: { card } });

    expect([momentOf(foul)?.title, momentOf(behaviour)?.title]).toEqual([title, title]);
  });

  it("tells who enters and who leaves in a substitution", () => {
    const substitution = matchEvent(7, {
      type: "SUBSTITUTION",
      player: PLAYER,
      substitution: { replacement: { name: "Rita Lobo" } },
    });

    expect(momentOf(substitution)?.title).toBe("Substituição no Aurora: entra Rita Lobo, sai Nina Prado");
  });

  it("tells an own goal by the Team that scored it", () => {
    expect(momentOf(matchEvent(7, { type: "OWN_GOAL_AGAINST", team: "AWAY", ...PLACED }))?.title).toBe(
      "Gol contra de Nina Prado (Boreal)",
    );
  });

  it.each([
    [1, "Início do 1º tempo", "Fim do 1º tempo"],
    [2, "Início do 2º tempo", "Fim do 2º tempo"],
    [3, "Início do 1º tempo da prorrogação", "Fim do 1º tempo da prorrogação"],
    [4, "Início do 2º tempo da prorrogação", "Fim do 2º tempo da prorrogação"],
    [5, "Início da Disputa de Pênaltis", "Fim da Disputa de Pênaltis"],
  ])("tells the start and the end of period %i", (period, start, end) => {
    const titles = ["PERIOD_START", "PERIOD_END"].map((type) => momentOf(matchEvent(7, { type, period }))?.title);

    expect(titles).toEqual([start, end]);
  });

  it.each([
    ["a pass", pass(7)],
    ["a foul without a card", matchEvent(7, { type: "FOUL_COMMITTED", ...PLACED })],
    [
      "a foul with details and no card",
      matchEvent(7, { type: "FOUL_COMMITTED", ...PLACED, foulCommitted: { penalty: true } }),
    ],
    ["the own goal seen by the Team it counts for", matchEvent(7, { type: "OWN_GOAL_FOR" })],
  ])("tells nothing of %s", (_what, body) => {
    expect(momentOf(body)).toBeNull();
  });

  it.each([
    [2, "2º tempo, 71:04"],
    [5, "Disputa de Pênaltis"],
  ])("says when it was in period %i", (period, when) => {
    expect(momentOf(shot(7, {}, { period, minute: 71, second: 4 }))?.when).toBe(when);
  });
});

describe("formatMatchTime", () => {
  it.each([
    [{ minute: 0, second: 0 }, "00:00"],
    [{ minute: 7, second: 5 }, "07:05"],
    [{ minute: 120, second: 59 }, "120:59"],
  ])("writes %o as %s", (time, written) => {
    expect(formatMatchTime(time)).toBe(written);
  });
});
