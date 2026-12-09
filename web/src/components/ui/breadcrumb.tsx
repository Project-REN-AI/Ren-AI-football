// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { ChevronRight } from "lucide-react";
import Link from "next/link";
import { ICON_STROKE } from "./icon";

export interface Crumb {
  readonly label: string;
  readonly href: string;
}

/** The trail to the current page, separated by chevrons; the last crumb is the current page and is not a link. */
export function Breadcrumb({ trail, current }: { readonly trail: readonly Crumb[]; readonly current: string }) {
  return (
    <nav aria-label="Trilha" className="text-sm text-muted-foreground">
      <ol className="flex flex-wrap items-center gap-1">
        {trail.map(({ label, href }) => (
          <li key={href} className="flex items-center gap-1">
            <Link href={href} className="hover:text-foreground hover:underline">
              {label}
            </Link>
            <ChevronRight aria-hidden="true" className="size-4" strokeWidth={ICON_STROKE} />
          </li>
        ))}
        <li aria-current="page" className="font-semibold text-foreground">
          {current}
        </li>
      </ol>
    </nav>
  );
}
