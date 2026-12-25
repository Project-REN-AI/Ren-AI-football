// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { type ReactNode, useId } from "react";
import { describeEvent, describeFreezeFrame } from "../../domain/event-description";
import type { TeamNamesBySide } from "../../domain/key-moment";
import type { FreezeFrame, MatchEvent, Side } from "../../domain/match-event";
import { PITCH, type PitchPoint, sideOf, toPitchPoint } from "../../domain/pitch";
import { StatusBadge } from "../ui/badge";

const MARGIN = 5;
const VIEW_BOX = [-MARGIN, -MARGIN, PITCH.length + 2 * MARGIN, PITCH.width + 2 * MARGIN].join(" ");
const LINE = 0.4;
const PLAYER_SIZE = 1.6;
const KEEPER_SIZE = 2.4;
const EARLIER_SIZE = 1.1;
const SMALLEST_AREA_CORNERS = 3;

const LOOK: Readonly<Record<Side, { readonly solid: string; readonly hollow: string; readonly attack: string }>> = {
  HOME: { solid: "fill-chart-3", hollow: "fill-none stroke-chart-3", attack: "ataca para a direita" },
  AWAY: { solid: "fill-chart-4", hollow: "fill-none stroke-chart-4", attack: "ataca para a esquerda" },
};

interface ReplayPitchProps {
  readonly events: readonly MatchEvent[];
  readonly teams: TeamNamesBySide;
  readonly playersNeverShown: boolean;
}

/**
 * The pitch with `events`, in ascending order: the last one is the current, with its freeze frame when it has one, and
 * the others are where the play came from. The text of the current event describes the drawing.
 */
export function ReplayPitch({ events, teams, playersNeverShown }: ReplayPitchProps) {
  const descriptionId = useId();
  const current = events.at(-1);
  const frame = current?.freezeFrame;
  return (
    <section aria-label="Campo" className="grid gap-3">
      <h2 className="font-display text-xl font-bold">Campo</h2>
      <output aria-label="Aviso do campo">
        {playersNeverShown ? (
          <StatusBadge status="info" className="text-sm">
            A posição dos jogadores não está disponível nesta Partida.
          </StatusBadge>
        ) : null}
      </output>
      <svg role="img" aria-label="Campo" aria-describedby={descriptionId} viewBox={VIEW_BOX} className="max-w-3xl">
        <PitchLines />
        {events.slice(0, -1).map((event) => (
          <EarlierEvent key={event.index} event={event} />
        ))}
        {current === undefined ? null : (
          <g key={current.index}>
            {frame === undefined ? null : <VisibleArea corners={frame.visibleArea} team={current.team} />}
            <CurrentEvent event={current} />
            {frame?.players.map((player, position) => (
              <FramePlayer key={position} player={player} team={current.team} teams={teams} />
            ))}
          </g>
        )}
      </svg>
      <div id={descriptionId} className="grid gap-1 text-sm">
        {current === undefined ? <p>Nenhum evento ainda.</p> : <Description event={current} teams={teams} />}
      </div>
      <Legend teams={teams} />
    </section>
  );
}

function TeamShape({ side, size, look }: { readonly side: Side; readonly size: number; readonly look: string }) {
  if (side === "HOME") return <circle r={size} strokeWidth={LINE} className={look} />;
  const tip = size * 1.25;
  return <polygon points={`0,${-tip} ${tip},0 0,${tip} ${-tip},0`} strokeWidth={LINE} className={look} />;
}

interface MarkProps {
  readonly at: PitchPoint;
  readonly title: string;
  readonly children: ReactNode;
}

function Mark({ at, title, children }: MarkProps) {
  return (
    <g transform={`translate(${at.x} ${at.y})`}>
      <title>{title}</title>
      {children}
    </g>
  );
}

function PitchLines() {
  const { length, width } = PITCH;
  return (
    <g className="fill-none stroke-input" strokeWidth={LINE}>
      <rect width={length} height={width} />
      <line x1={length / 2} x2={length / 2} y2={width} />
      <circle cx={length / 2} cy={width / 2} r="10" />
      <rect y="18" width="18" height="44" />
      <rect y="30" width="6" height="20" />
      <rect x="-2" y="36" width="2" height="8" />
      <rect x="102" y="18" width="18" height="44" />
      <rect x="114" y="30" width="6" height="20" />
      <rect x="120" y="36" width="2" height="8" />
    </g>
  );
}

function EarlierEvent({ event: { location, team } }: { readonly event: MatchEvent }) {
  if (location === undefined) return null;
  return (
    <Mark at={toPitchPoint(location, team)} title="Evento anterior">
      <TeamShape side={team} size={EARLIER_SIZE} look={LOOK[team].hollow} />
    </Mark>
  );
}

function CurrentEvent({ event: { endLocation, location, team } }: { readonly event: MatchEvent }) {
  if (location === undefined) return null;
  const start = toPitchPoint(location, team);
  const end = endLocation === undefined ? null : toPitchPoint(endLocation, team);
  return (
    <>
      {end === null ? null : (
        <>
          <line x1={start.x} y1={start.y} x2={end.x} y2={end.y} className="stroke-foreground" strokeWidth={LINE}>
            <title>Trajeto do evento atual</title>
          </line>
          <Mark at={end} title="Fim do evento atual">
            <circle r="0.8" className="fill-foreground" />
          </Mark>
        </>
      )}
      <Mark at={start} title="Evento atual">
        <TeamShape side={team} size={PLAYER_SIZE} look={LOOK[team].solid} />
        <circle
          r="3.4"
          strokeWidth="0.7"
          className="animate-mark-in fill-none stroke-foreground motion-reduce:animate-none"
        />
      </Mark>
    </>
  );
}

function FramePlayer({
  player,
  team,
  teams,
}: {
  readonly player: FreezeFrame["players"][number];
  readonly team: Side;
  readonly teams: TeamNamesBySide;
}) {
  const side = sideOf(player, team);
  const { hollow, solid } = LOOK[side];
  const title = `${player.keeper ? "Goleiro" : "Jogador"} do time ${teams[side]}${player.actor ? ", quem age" : ""}`;
  return (
    <Mark at={toPitchPoint(player.location, team)} title={title}>
      {player.keeper ? <TeamShape side={side} size={KEEPER_SIZE} look={hollow} /> : null}
      <TeamShape side={side} size={PLAYER_SIZE} look={solid} />
      {player.actor ? <circle r="0.7" className="fill-background" /> : null}
    </Mark>
  );
}

function VisibleArea({ corners, team }: { readonly corners: FreezeFrame["visibleArea"]; readonly team: Side }) {
  if (corners.length < SMALLEST_AREA_CORNERS) return null;
  const points = corners.map((corner) => toPitchPoint(corner, team)).map(({ x, y }) => `${x},${y}`);
  return (
    <polygon
      points={points.join(" ")}
      className="fill-none stroke-muted-foreground"
      strokeWidth={LINE}
      strokeDasharray="1.5 1"
    >
      <title>Área visível</title>
    </polygon>
  );
}

function Legend({ teams }: { readonly teams: TeamNamesBySide }) {
  return (
    <ul aria-label="Legenda do campo" className="flex flex-wrap gap-4 text-sm">
      {(["HOME", "AWAY"] as const).map((side) => (
        <li key={side} className="flex items-center gap-2">
          <svg aria-hidden="true" viewBox="-2 -2 4 4" className="size-4">
            <TeamShape side={side} size={PLAYER_SIZE} look={LOOK[side].solid} />
          </svg>
          <span>{`${teams[side]} ${LOOK[side].attack}`}</span>
        </li>
      ))}
    </ul>
  );
}

function Description({ event, teams }: { readonly event: MatchEvent; readonly teams: TeamNamesBySide }) {
  const frame = describeFreezeFrame(event, teams);
  return (
    <>
      <p className="font-semibold">{describeEvent(event, teams)}</p>
      {frame === null ? null : <p className="text-muted-foreground">{frame}</p>}
    </>
  );
}
