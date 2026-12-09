// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import Link from "next/link";
import type { Match } from "../../domain/catalog";
import { formatInstant, formatMatchResult } from "../../domain/catalog-format";
import { EmptyState } from "../ui/empty-state";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "../ui/table";
import { MatchStatusBadge } from "./match-status-badge";
import { TeamLink } from "./team-link";

/**
 * The Matches of a Season in the order the catalog lists them, by start, each a link to the Match, with its Teams by
 * the name they had then, each a link to the Team, its MatchStatus and, once FINISHED, its MatchResult; or the text
 * that says the Season has none.
 */
export function MatchTable({ matches }: { readonly matches: readonly Match[] }) {
  if (matches.length === 0) return <EmptyState>Nenhuma Partida nesta Temporada.</EmptyState>;
  return (
    <Table caption="Partidas">
      <TableHead>
        <TableRow>
          <TableHeader>Data e hora</TableHeader>
          <TableHeader>Mandante</TableHeader>
          <TableHeader>Visitante</TableHeader>
          <TableHeader>Estado</TableHeader>
          <TableHeader>Resultado</TableHeader>
        </TableRow>
      </TableHead>
      <TableBody>
        {matches.map(({ id, startsAt, homeTeam, awayTeam, status, result }) => (
          <TableRow key={id}>
            <TableCell>
              <Link href={`/matches/${id}`} className="font-semibold tabular-nums hover:underline">
                <time dateTime={startsAt}>{formatInstant(startsAt)}</time>
              </Link>
            </TableCell>
            <TableCell>
              <TeamLink team={homeTeam} />
            </TableCell>
            <TableCell>
              <TeamLink team={awayTeam} />
            </TableCell>
            <TableCell>
              <MatchStatusBadge status={status} />
            </TableCell>
            <TableCell className="tabular-nums">{result === undefined ? "—" : formatMatchResult(result)}</TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  );
}
