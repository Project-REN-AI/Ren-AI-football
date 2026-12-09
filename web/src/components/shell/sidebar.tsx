// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import Link from "next/link";
import { Lockup } from "../../brand/logo";
import { cn } from "../../lib/cn";
import { ICON_STROKE } from "../ui/icon";
import { isCurrent, NAVIGATION } from "./navigation";

export const SIDEBAR_ID = "sidebar";

/**
 * The sidebar: the lockup and the main navigation, the current page marked by aria-current and a bar in the primary
 * color. Always shown on wide screens; on narrow
 * ones it floats over the page while open, and following a link closes it.
 */
export function Sidebar({
  pathname,
  open,
  onNavigate,
}: {
  readonly pathname: string | null;
  readonly open: boolean;
  readonly onNavigate: () => void;
}) {
  return (
    <aside
      id={SIDEBAR_ID}
      className={cn(
        "w-60 shrink-0 flex-col border-r bg-background lg:static lg:flex lg:shadow-none",
        open ? "fixed inset-y-0 left-0 z-40 flex shadow-lg" : "hidden",
      )}
    >
      <Link href="/" onClick={onNavigate} className="flex h-14 items-center border-b px-4 text-lg">
        <Lockup />
      </Link>
      <nav aria-label="Principal" className="grid gap-1 py-3">
        {NAVIGATION.map(({ href, label, icon: Icon }) => {
          const current = isCurrent(href, pathname);
          return (
            <Link
              key={href}
              href={href}
              onClick={onNavigate}
              aria-current={current ? "page" : undefined}
              className={cn(
                "flex h-control items-center gap-3 border-l-2 px-4 text-sm",
                current
                  ? "border-primary bg-accent font-semibold text-accent-foreground"
                  : "border-transparent text-muted-foreground hover:bg-accent hover:text-accent-foreground",
              )}
            >
              <Icon aria-hidden="true" className="size-5" strokeWidth={ICON_STROKE} />
              {label}
            </Link>
          );
        })}
      </nav>
    </aside>
  );
}
