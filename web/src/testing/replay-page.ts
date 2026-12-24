// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { screen, within } from "@testing-library/react";
import { REPLAY_ID } from "./live-fixtures";

/** The Match the screens under test reproduce, Aurora against Boreal. */
export const MATCH = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
export const NOT_FOUND = "Não encontramos esse Replay. Ele pode ter expirado.";

export function historyFrom(from: number, replay = REPLAY_ID): string {
  return `GET /replays/${replay}/events?from=${from}&limit=200`;
}

export function scoreboardAt(index: number): string {
  return `GET /replays/${REPLAY_ID}/scoreboard?index=${index}`;
}

export function snapshot(home = 0, away = 0, state = "PLAYING", missingEvents = 0): unknown {
  return { type: "SNAPSHOT", state, scoreboard: { home, away }, missingEvents };
}

export function gapMessage(missingEvents: number): unknown {
  return { type: "GAP", missingEvents };
}

export function eventMessage(event: unknown, home = 0, away = 0, penaltyShootout?: unknown): unknown {
  return {
    type: "EVENT",
    event,
    scoreboard: { home, away, ...(penaltyShootout === undefined ? {} : { penaltyShootout }) },
  };
}

export function status(name: string): string | null {
  return screen.getByRole("status", { name }).textContent;
}

export function timeline(): (string | null)[] {
  const list = screen.queryByRole("list", { name: "Linha do tempo" });
  return list === null
    ? []
    : within(list)
        .queryAllByRole("listitem")
        .map((item) => item.textContent);
}

export function announced(): (string | null)[] {
  return [...screen.getByRole("log", { name: "Momentos principais" }).children].map((line) => line.textContent);
}

export function onThePitch(): string | null | undefined {
  return within(screen.getByRole("region", { name: "Campo" })).getAllByRole("paragraph")[0]?.textContent;
}
