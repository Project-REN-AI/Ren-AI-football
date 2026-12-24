// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { ReplayState } from "../../domain/replay";
import { StatusBadge } from "../ui/badge";
import type { Status } from "../ui/status";

const LOOK: Readonly<Record<ReplayState, { readonly status: Status; readonly label: string }>> = {
  PLAYING: { status: "info", label: "Em reprodução" },
  PAUSED: { status: "warning", label: "Pausado" },
  COMPLETED: { status: "success", label: "Concluído" },
  ENDED: { status: "info", label: "Encerrado" },
};

/** The state of a Replay as a soft badge with its icon and its name in Portuguese. */
export function ReplayStateBadge({ state }: { readonly state: ReplayState }) {
  const { status, label } = LOOK[state];
  return <StatusBadge status={status}>{label}</StatusBadge>;
}
