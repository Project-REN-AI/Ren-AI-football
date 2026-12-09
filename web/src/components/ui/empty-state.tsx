// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { ReactNode } from "react";
import { ICON_STROKE } from "./icon";

function PitchOutline() {
  return (
    <svg aria-hidden="true" viewBox="0 0 120 80" className="h-16 w-24 text-muted-foreground" fill="none">
      <g stroke="currentColor" strokeWidth={ICON_STROKE}>
        <rect x="2" y="2" width="116" height="76" />
        <line x1="60" y1="2" x2="60" y2="78" />
        <circle cx="60" cy="40" r="10" />
        <rect x="2" y="22" width="16" height="36" />
        <rect x="102" y="22" width="16" height="36" />
      </g>
    </svg>
  );
}

/** An empty listing: a pitch drawn in line, the text that says what is missing and, when there is one, an action. */
export function EmptyState({ children, action }: { readonly children: string; readonly action?: ReactNode }) {
  return (
    <output className="grid justify-items-center gap-3 border p-8 text-center text-sm">
      <PitchOutline />
      <p>{children}</p>
      {action}
    </output>
  );
}
