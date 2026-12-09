// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Page, TeamSummary } from "../../domain/catalog";
import { EmptyState } from "../ui/empty-state";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "../ui/table";
import { TeamLink } from "./team-link";

/**
 * The Teams of a Season by their current name, each a link to the Team, and how many it leaves out when the Season has
 * more than the page; or the text that says the Season has none.
 */
export function TeamList({ teams }: { readonly teams: Page<TeamSummary> }) {
  if (teams.total === 0) return <EmptyState>Nenhum Time nesta Temporada.</EmptyState>;
  return (
    <>
      <Table caption="Times">
        <TableHead>
          <TableRow>
            <TableHeader>Time</TableHeader>
          </TableRow>
        </TableHead>
        <TableBody>
          {teams.items.map((team) => (
            <TableRow key={team.id}>
              <TableCell className="font-semibold">
                <TeamLink team={team} />
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
      {teams.items.length < teams.total ? (
        <p className="text-sm text-muted-foreground">
          Mostrando {teams.items.length} de {teams.total} Times.
        </p>
      ) : null}
    </>
  );
}
