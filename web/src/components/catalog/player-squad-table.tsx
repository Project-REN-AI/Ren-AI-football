// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import Link from "next/link";
import type { Page, PlayerSquadMembership } from "../../domain/catalog";
import { EmptyState } from "../ui/empty-state";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "../ui/table";

/**
 * One page of the Squad Memberships of a Player, each with its Season as a link to the Season, its Team as a link to
 * the Squad of the Team in that Season, its shirt number and its position, or a dash where the Data Provider gives
 * none; or the text that says the Player is in no Squad.
 */
export function PlayerSquadTable({ squads }: { readonly squads: Page<PlayerSquadMembership> }) {
  if (squads.total === 0) return <EmptyState>Nenhum Elenco deste Jogador.</EmptyState>;
  return (
    <Table caption="Elencos">
      <TableHead>
        <TableRow>
          <TableHeader>Temporada</TableHeader>
          <TableHeader>Time</TableHeader>
          <TableHeader>Camisa</TableHeader>
          <TableHeader>Posição</TableHeader>
        </TableRow>
      </TableHead>
      <TableBody>
        {squads.items.map(({ team, season, shirtNumber, position }) => (
          <TableRow key={`${season.id}-${team.id}`}>
            <TableCell className="tabular-nums">
              <Link href={`/seasons/${season.id}`} className="hover:underline">
                {season.label}
              </Link>
            </TableCell>
            <TableCell className="font-semibold">
              <Link href={`/teams/${team.id}?season=${season.id}`} className="hover:underline">
                {team.name}
              </Link>
            </TableCell>
            <TableCell className="tabular-nums">{shirtNumber ?? "—"}</TableCell>
            <TableCell>{position ?? "—"}</TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  );
}
