// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { ChevronLeft, ChevronRight } from "lucide-react";
import Link from "next/link";
import { ICON_STROKE } from "./icon";

/**
 * The pagination of a listing: which page of how many and links to the previous and the next one, built by `href`
 * from a page number counted from 1. Shows nothing when the listing fits in one page.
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
    <nav aria-label="Paginação" className="flex items-center justify-between gap-4 text-sm">
      {page > 1 ? (
        <Link href={href(page - 1)} className="inline-flex items-center gap-1 hover:underline">
          <ChevronLeft aria-hidden="true" className="size-4" strokeWidth={ICON_STROKE} />
          Anterior
        </Link>
      ) : (
        <span />
      )}
      <span>
        Página {page} de {pages}
      </span>
      {page < pages ? (
        <Link href={href(page + 1)} className="inline-flex items-center gap-1 hover:underline">
          Próxima
          <ChevronRight aria-hidden="true" className="size-4" strokeWidth={ICON_STROKE} />
        </Link>
      ) : (
        <span />
      )}
    </nav>
  );
}
