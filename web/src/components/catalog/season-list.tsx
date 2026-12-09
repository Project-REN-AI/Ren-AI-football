// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import Link from "next/link";
import type { Season } from "../../domain/catalog";
import { formatCalendarDate } from "../../domain/catalog-format";
import { EmptyState } from "../ui/empty-state";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "../ui/table";

/** The Seasons of a Competition, the latest first as the catalog lists them, or the text that says there is none. */
export function SeasonList({ seasons }: { readonly seasons: readonly Season[] }) {
  if (seasons.length === 0) return <EmptyState>Nenhuma Temporada nesta Competição.</EmptyState>;
  return (
    <Table caption="Temporadas">
      <TableHead>
        <TableRow>
          <TableHeader>Temporada</TableHeader>
          <TableHeader>Início</TableHeader>
          <TableHeader>Fim</TableHeader>
        </TableRow>
      </TableHead>
      <TableBody>
        {seasons.map(({ id, label, startDate, endDate }) => (
          <TableRow key={id}>
            <TableCell>
              <Link href={`/seasons/${id}`} className="font-semibold tabular-nums hover:underline">
                {label}
              </Link>
            </TableCell>
            <TableCell className="tabular-nums">{formatCalendarDate(startDate)}</TableCell>
            <TableCell className="tabular-nums">{formatCalendarDate(endDate)}</TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  );
}
