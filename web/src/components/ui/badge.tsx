// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cn } from "../../lib/cn";
import { ICON_STROKE } from "./icon";
import { STATUS_LOOK, type Status } from "./status";

/** A soft state badge: the status picks the icon and colors, and the label is always written out. */
export function StatusBadge({
  status,
  children,
  className,
}: {
  readonly status: Status;
  readonly children: string;
  readonly className?: string;
}) {
  const { icon: Icon, soft } = STATUS_LOOK[status];
  return (
    <span className={cn("inline-flex items-center gap-1 px-2 py-0.5 text-xs font-semibold", soft, className)}>
      <Icon aria-hidden="true" className="size-4 shrink-0" strokeWidth={ICON_STROKE} />
      {children}
    </span>
  );
}
