// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Goals } from "../../domain/catalog";
import { formatMatchTime, PERIOD_LABEL, type TeamNamesBySide } from "../../domain/key-moment";
import type { MatchTime } from "../../domain/replay";
import { formatScoreboard } from "../../domain/scoreboard";
import type { ReplayView } from "../../live/replay-session";
import { EmptyState } from "../ui/empty-state";
import { FailureAlert } from "../ui/failure-alert";
import { Timeline } from "../ui/timeline";
import { ReplayPitch } from "./replay-pitch";
import { ReplayStateBadge } from "./replay-state-badge";

const CONNECTION_NOTICE: Readonly<Record<ReplayView["connection"], string>> = {
  connecting: "Conectando…",
  open: "",
  reconnecting: "Reconectando…",
  closed: "",
};

function phrase(teams: TeamNamesBySide, goals: Goals | null): string {
  return `${teams.HOME} ${goals === null ? "x" : formatScoreboard(goals)} ${teams.AWAY}`;
}

function MatchClock({ clock }: { readonly clock: MatchTime | null }) {
  return (
    <p role="timer" aria-label="Relógio" className="flex items-baseline gap-2 tabular-nums">
      <span className="font-display text-xl font-bold">{clock === null ? "--:--" : formatMatchTime(clock)}</span>{" "}
      <span className="text-sm text-muted-foreground">{clock === null ? "" : PERIOD_LABEL[clock.period]}</span>
    </p>
  );
}

/** What is known of a Replay, with the live region that announces its key moments. */
export function ReplayPanel({ view, teams }: { readonly view: ReplayView; readonly teams: TeamNamesBySide }) {
  const { announcements, clock, connection, failure, latestEvents, moments, scoreboard, state } = view;
  return (
    <div className="grid gap-6">
      {failure === null ? null : <FailureAlert failure={failure} />}
      <div className="grid gap-2">
        <output aria-label="Placar" className="font-display text-2xl font-bold tabular-nums">
          {phrase(teams, scoreboard)}
        </output>
        {scoreboard?.penaltyShootout === undefined ? null : (
          <p className="flex flex-wrap gap-2 text-lg tabular-nums">
            <span aria-hidden="true">{PERIOD_LABEL[5]}:</span>
            <output aria-label={PERIOD_LABEL[5]} className="font-semibold">
              {phrase(teams, scoreboard.penaltyShootout)}
            </output>
          </p>
        )}
        <div className="flex flex-wrap items-center gap-4">
          <MatchClock clock={clock} />
          {state === null ? null : <ReplayStateBadge state={state} />}
          <output aria-label="Conexão" className="text-sm text-muted-foreground">
            {CONNECTION_NOTICE[connection]}
          </output>
        </div>
      </div>
      <ReplayPitch events={latestEvents} teams={teams} />
      <section aria-label="Linha do tempo" className="grid gap-3">
        <h2 className="font-display text-xl font-bold">Linha do tempo</h2>
        {moments.length === 0 ? (
          <EmptyState>Nenhum momento principal ainda.</EmptyState>
        ) : (
          <Timeline label="Linha do tempo" events={moments} />
        )}
      </section>
      <div role="log" aria-label="Momentos principais" className="sr-only">
        {announcements.map(({ key, title, when }) => (
          <p key={key}>{`${title}. ${when}`}</p>
        ))}
      </div>
    </div>
  );
}
