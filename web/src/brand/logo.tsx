// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { MARK } from "./mark";

export const PRODUCT_NAME = "Ren Football";

function LogoMark({ className }: { readonly className: string }) {
  const { viewBox, trail, goal, ball } = MARK;
  return (
    <svg aria-hidden="true" focusable="false" viewBox={viewBox} className={className}>
      <rect width="24" height="24" className="fill-primary" />
      <path
        d={trail.d}
        fill="none"
        strokeWidth={trail.strokeWidth}
        strokeDasharray={trail.dash}
        className="stroke-primary-foreground"
      />
      <path d={goal.d} fill="none" strokeWidth={goal.strokeWidth} className="stroke-primary-foreground" />
      <circle cx={ball.cx} cy={ball.cy} r={ball.r} className="fill-highlight" />
    </svg>
  );
}

/** The lockup: the mark followed by the product name, whose text is the accessible name. */
export function Lockup({ markClassName = "size-6" }: { readonly markClassName?: string }) {
  return (
    <span className="inline-flex items-center gap-2 font-display font-extrabold tracking-tight">
      <LogoMark className={markClassName} />
      <span>{PRODUCT_NAME}</span>
    </span>
  );
}
