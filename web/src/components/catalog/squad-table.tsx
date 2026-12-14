// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import Link from "next/link";
import type { Page, SquadMembership } from "../../domain/catalog";
import { EmptyState } from "../ui/empty-state";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "../ui/table";

/**
 * One page of the Squad of a Team in a Season, each Squad Membership with its shirt number, its Player as a link to the
 * Player and its position, or a dash where the Data Provider gives none; or the text that says the Squad is empty.
 */
export function SquadTable({ squad }: { readonly squad: Page<SquadMembership> }) {
  if (squad.total === 0) return <EmptyState>Nenhum Jogador no Elenco desta Temporada.</EmptyState>;
  return (
    <Table caption="Elenco">
      <TableHead>
        <TableRow>
          <TableHeader>Camisa</TableHeader>
          <TableHeader>Jogador</TableHeader>
          <TableHeader>Posição</TableHeader>
        </TableRow>
      </TableHead>
      <TableBody>
        {squad.items.map(({ player, shirtNumber, position }, index) => (
          <TableRow key={`${player.id}-${index}`}>
            <TableCell className="tabular-nums">{shirtNumber ?? "—"}</TableCell>
            <TableCell className="font-semibold">
              <Link href={`/players/${player.id}`} className="hover:underline">
                {player.name}
              </Link>
            </TableCell>
            <TableCell>{position ?? "—"}</TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  );
}
