// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { ChevronLeft, ChevronRight } from "lucide-react";
import Link from "next/link";
import { pageWindow } from "../../domain/pagination";
import { ICON_STROKE } from "./icon";

/**
 * The numbered pagination of a listing: links to the previous page, to the pages around the current one and to the
 * next, built by `href` from a page number counted from 1. Shows nothing when the listing fits in one page.
 */
export function Pager({
  page,
  pages,
  href,
}: {
  readonly page: number;
  readonly pages: number;
  readonly href: (page: number) => string;
}) {
  if (pages <= 1) return null;
  return (
    <nav aria-label="Paginação" className="flex flex-wrap items-center gap-2 text-sm">
      {page > 1 ? (
        <Link href={href(page - 1)} className="inline-flex h-control items-center gap-1 px-2 hover:underline">
          <ChevronLeft aria-hidden="true" className="size-4" strokeWidth={ICON_STROKE} />
          Anterior
        </Link>
      ) : null}
      <ol className="flex items-center gap-1">
        {pageWindow(page, pages).map((entry, index) => (
          <li key={entry === "gap" ? `gap-${index}` : entry}>
            {entry === "gap" ? (
              <span className="px-2 text-muted-foreground">…</span>
            ) : entry === page ? (
              <span
                aria-current="page"
                className="inline-flex size-control items-center justify-center border font-semibold"
              >
                {entry}
              </span>
            ) : (
              <Link
                href={href(entry)}
                aria-label={`Página ${entry}`}
                className="inline-flex size-control items-center justify-center hover:bg-accent"
              >
                {entry}
              </Link>
            )}
          </li>
        ))}
      </ol>
      {page < pages ? (
        <Link href={href(page + 1)} className="inline-flex h-control items-center gap-1 px-2 hover:underline">
          Próxima
          <ChevronRight aria-hidden="true" className="size-4" strokeWidth={ICON_STROKE} />
        </Link>
      ) : null}
    </nav>
  );
}
