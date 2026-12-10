// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import Link from "next/link";
import type { Competition, TeamSeason } from "../../domain/catalog";
import { EmptyState } from "../ui/empty-state";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "../ui/table";

/**
 * The Seasons a Team plays in, the one that starts last first, each a link to the Season and to its Competition when
 * `competitions` has it; or the text that says the Team plays in none.
 */
export function TeamSeasonList({
  seasons,
  competitions,
}: {
  readonly seasons: readonly TeamSeason[];
  readonly competitions: ReadonlyMap<string, Competition>;
}) {
  if (seasons.length === 0) return <EmptyState>Nenhuma Temporada deste Time.</EmptyState>;
  return (
    <Table caption="Temporadas">
      <TableHead>
        <TableRow>
          <TableHeader>Temporada</TableHeader>
          <TableHeader>Competição</TableHeader>
        </TableRow>
      </TableHead>
      <TableBody>
        {seasons.map(({ id, competition, label }) => {
          const known = competitions.get(competition);
          return (
            <TableRow key={id}>
              <TableCell>
                <Link href={`/seasons/${id}`} className="font-semibold tabular-nums hover:underline">
                  {label}
                </Link>
              </TableCell>
              <TableCell>
                {known === undefined ? (
                  "—"
                ) : (
                  <Link href={`/competitions/${known.id}`} className="hover:underline">
                    {known.name}
                  </Link>
                )}
              </TableCell>
            </TableRow>
          );
        })}
      </TableBody>
    </Table>
  );
}
