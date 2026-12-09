// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { ReactNode } from "react";
import { cn } from "../../lib/cn";
import { ICON_STROKE } from "./icon";
import { STATUS_LOOK, type Status } from "./status";

const URGENT: ReadonlySet<Status> = new Set(["error", "warning"]);

/**
 * A soft alert with the icon of its status and a written title. Errors and warnings are announced at once
 * (role alert); success and info politely (role status).
 */
export function Alert({
  status,
  title,
  children,
  className,
}: {
  readonly status: Status;
  readonly title: string;
  readonly children?: ReactNode;
  readonly className?: string;
}) {
  const { icon: Icon, soft } = STATUS_LOOK[status];
  return (
    <div role={URGENT.has(status) ? "alert" : "status"} className={cn("flex gap-3 p-4 text-sm", soft, className)}>
      <Icon aria-hidden="true" className="size-5 shrink-0" strokeWidth={ICON_STROKE} />
      <div className="grid gap-1">
        <p className="font-semibold">{title}</p>
        {children}
      </div>
    </div>
  );
}
