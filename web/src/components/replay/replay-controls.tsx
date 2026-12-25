// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { type ComponentProps, useState } from "react";
import { formatMatchTime, PERIOD_LABEL } from "../../domain/key-moment";
import { isOver, REPLAY_SPEEDS } from "../../domain/replay";
import type { ReplayControls, ReplayView } from "../../live/replay-session";
import { Button, DestructiveButton } from "../ui/button";
import { ConfirmationDialog } from "../ui/confirmation-dialog";
import { FailureAlert } from "../ui/failure-alert";

interface ReplayControlsProps {
  readonly view: ReplayView;
  readonly controls: ReplayControls;
}

function whenAvailable(available: boolean, act: () => void): ComponentProps<"button"> {
  return { type: "button", "aria-disabled": !available, onClick: available ? act : undefined };
}

const ROW = "flex min-w-0 flex-wrap items-center gap-2";

interface EndCommandProps extends ReplayControlsProps {
  readonly available: boolean;
}

function EndCommand({ view, controls, available }: EndCommandProps) {
  const [asked, setAsked] = useState(false);
  return (
    <ConfirmationDialog
      open={asked && goesOn(view)}
      onOpenChange={(open) => setAsked(open && available)}
      title="Encerrar o Replay?"
      description="O Replay termina e não pode ser retomado."
      confirm="Encerrar Replay"
      onConfirm={() => controls.command({ type: "end" })}
    >
      <DestructiveButton aria-disabled={!available}>Encerrar</DestructiveButton>
    </ConfirmationDialog>
  );
}

/**
 * The commands of a Replay. One that is not available stays in its place and keeps the focus, but does nothing. Ending
 * it, which cannot be undone, asks for confirmation first.
 */
export function ReplayCommands({ view, controls }: ReplayControlsProps) {
  const { command, speed, state } = view;
  const available = state !== null && goesOn(view) && !command.pending;
  const paused = state === "PAUSED";
  return (
    <fieldset aria-label="Controles do Replay" className="grid min-w-0 gap-2">
      <div className={ROW}>
        <Button {...whenAvailable(available, () => controls.command({ type: paused ? "resume" : "pause" }))}>
          {paused ? "Retomar" : "Pausar"}
        </Button>
        <fieldset aria-label="Velocidade" className={ROW}>
          {REPLAY_SPEEDS.map((option) => (
            <Button
              key={option}
              variant={option === speed ? "default" : "outline"}
              aria-pressed={option === speed}
              {...whenAvailable(available, () => controls.command({ type: "speed", speed: option }))}
            >
              {`${option}x`}
            </Button>
          ))}
        </fieldset>
        <EndCommand view={view} controls={controls} available={available} />
      </div>
      {command.failure === null ? null : <FailureAlert failure={command.failure} />}
    </fieldset>
  );
}

function goesOn({ connection, state }: ReplayView): boolean {
  return connection !== "closed" && !isOver(state);
}

function pointName(view: ReplayView): string {
  const { latestIndex, rewoundTo } = view;
  if (latestIndex === 0) return "";
  if (rewoundTo !== null) return "No passado";
  return goesOn(view) ? "Ao vivo" : "No fim";
}

/** Chooses which of the points already published the screen shows, and tells whether it is the live one. */
export function ReplayPointPicker({ view, controls }: ReplayControlsProps) {
  const { clock, connection, latestIndex, rewoundTo } = view;
  const shown = rewoundTo ?? latestIndex;
  const open = connection !== "closed";
  function show(index: number) {
    if (!open) return;
    if (index >= latestIndex) controls.returnToLive();
    else controls.goTo(index);
  }
  return (
    <fieldset aria-label="Ponto da Partida" className="grid min-w-0 gap-2">
      <input
        type="range"
        aria-label="Ponto da Partida"
        aria-valuetext={clock === null ? undefined : `${formatMatchTime(clock)} ${PERIOD_LABEL[clock.period]}`}
        aria-disabled={!open}
        disabled={latestIndex === 0}
        min={1}
        max={Math.max(1, latestIndex)}
        value={Math.max(1, shown)}
        onChange={({ currentTarget }) => show(currentTarget.valueAsNumber)}
        className="h-control w-full max-w-3xl accent-primary disabled:opacity-50 aria-disabled:opacity-50"
      />
      <div className={ROW}>
        <Button variant="outline" {...whenAvailable(open && shown > 1, () => show(shown - 1))}>
          Evento anterior
        </Button>
        <Button variant="outline" {...whenAvailable(open && rewoundTo !== null, () => show(shown + 1))}>
          Próximo evento
        </Button>
        <Button variant="secondary" {...whenAvailable(rewoundTo !== null, () => controls.returnToLive())}>
          {goesOn(view) ? "Voltar ao vivo" : "Ir para o fim"}
        </Button>
        <output aria-label="Ponto exibido" className="text-sm font-semibold">
          {pointName(view)}
        </output>
      </div>
    </fieldset>
  );
}
