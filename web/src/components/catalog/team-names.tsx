// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Team } from "../../domain/catalog";
import { formatInstantDate } from "../../domain/catalog-format";
import { Timeline } from "../ui/timeline";

/**
 * Since when the current TeamName of a Team is in force and its former TeamNames, the latest first, each with its
 * period in Brasília time; or the text that says it never had another name.
 */
export function TeamNames({ team }: { readonly team: Team }) {
  return (
    <section className="grid gap-3">
      <p className="text-sm text-muted-foreground">Nome atual desde {formatInstantDate(team.name.since)}</p>
      <h2 className="font-display text-xl font-bold">Nomes anteriores</h2>
      {team.formerNames.length === 0 ? (
        <p className="text-sm">Nenhum nome anterior.</p>
      ) : (
        <Timeline
          label="Nomes anteriores"
          events={team.formerNames.map(({ name, since, until }) => ({
            key: `${name}-${since}`,
            title: name,
            when: `de ${formatInstantDate(since)} até ${formatInstantDate(until)}`,
          }))}
        />
      )}
    </section>
  );
}
