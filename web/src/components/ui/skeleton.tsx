// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cn } from "../../lib/cn";

/** A placeholder block with a moving shine, hidden from assistive technology; the caller sizes it. */
export function Skeleton({ className }: { readonly className?: string }) {
  return (
    <div aria-hidden="true" className={cn("relative overflow-hidden bg-muted", className)}>
      <div className="absolute inset-y-0 w-1/3 animate-shimmer bg-background/50 motion-reduce:hidden" />
    </div>
  );
}
