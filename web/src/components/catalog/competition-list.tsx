// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import Link from "next/link";
import type { Competition } from "../../domain/catalog";
import { EmptyState } from "../ui/empty-state";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "../ui/table";

/** The Competitions of the catalog, each a link to its Seasons, or the text that says there is none yet. */
export function CompetitionList({ competitions }: { readonly competitions: readonly Competition[] }) {
  if (competitions.length === 0) return <EmptyState>Nenhuma Competição no catálogo ainda.</EmptyState>;
  return (
    <Table caption="Competições">
      <TableHead>
        <TableRow>
          <TableHeader>Competição</TableHeader>
          <TableHeader>Área</TableHeader>
        </TableRow>
      </TableHead>
      <TableBody>
        {competitions.map(({ id, name, area }) => (
          <TableRow key={id}>
            <TableCell>
              <Link href={`/competitions/${id}`} className="font-semibold hover:underline">
                {name}
              </Link>
            </TableCell>
            <TableCell>{area}</TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  );
}
