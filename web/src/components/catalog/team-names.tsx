// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Team } from "../../domain/catalog";
import { formatInstantDate } from "../../domain/catalog-format";
import { EmptyState } from "../ui/empty-state";
import { Timeline } from "../ui/timeline";
import { CatalogSection } from "./catalog-page";

/**
 * Since when the current TeamName of a Team is in force and its former TeamNames, the latest first, each with its
 * period in Brasília time; or the text that says it never had another name.
 */
export function TeamNames({ team }: { readonly team: Team }) {
  return (
    <>
      <p className="text-sm text-muted-foreground">Nome atual desde {formatInstantDate(team.name.since)}</p>
      <CatalogSection title="Nomes anteriores">
        {team.formerNames.length === 0 ? (
          <EmptyState>Nenhum nome anterior.</EmptyState>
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
      </CatalogSection>
    </>
  );
}
