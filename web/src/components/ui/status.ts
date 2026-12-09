// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { CircleCheck, CircleX, Info, TriangleAlert, type LucideIcon } from "lucide-react";

export const STATUSES = ["error", "warning", "success", "info"] as const;
export type Status = (typeof STATUSES)[number];

interface StatusLook {
  readonly icon: LucideIcon;
  readonly soft: string;
}

/** The icon and soft colors of each status: a status is never told by color alone (ADR-0017). */
export const STATUS_LOOK: Readonly<Record<Status, StatusLook>> = {
  error: { icon: CircleX, soft: "bg-destructive-soft text-destructive-soft-foreground" },
  warning: { icon: TriangleAlert, soft: "bg-warning-soft text-warning-soft-foreground" },
  success: { icon: CircleCheck, soft: "bg-success-soft text-success-soft-foreground" },
  info: { icon: Info, soft: "bg-info-soft text-info-soft-foreground" },
};
