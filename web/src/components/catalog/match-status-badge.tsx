// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { MatchStatus } from "../../domain/catalog";
import { MATCH_STATUS_LABEL } from "../../domain/catalog-format";
import { StatusBadge } from "../ui/badge";
import type { Status } from "../ui/status";

const LOOK: Readonly<Record<MatchStatus, Status>> = {
  SCHEDULED: "info",
  IN_PLAY: "warning",
  FINISHED: "success",
  POSTPONED: "warning",
  CANCELLED: "error",
};

/** The MatchStatus as a soft badge with its icon and its name in Portuguese. */
export function MatchStatusBadge({ status }: { readonly status: MatchStatus }) {
  return <StatusBadge status={LOOK[status]}>{MATCH_STATUS_LABEL[status]}</StatusBadge>;
}
