// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { catalogClient } from "../../../catalog/catalog";
import { CatalogFailureAlert } from "../../../components/catalog/catalog-failure";
import { CatalogPage, COMPETITIONS_CRUMB } from "../../../components/catalog/catalog-page";
import { TeamNames } from "../../../components/catalog/team-names";
import { TeamSeasonList } from "../../../components/catalog/team-season-list";
import type { Competition } from "../../../domain/catalog";

export default async function TeamPage({ params }: { readonly params: Promise<{ readonly id: string }> }) {
  const { id } = await params;
  const catalog = catalogClient();
  const team = await catalog.getTeam(id);
  if (!team.ok) {
    return (
      <CatalogPage title="Time" trail={[COMPETITIONS_CRUMB]}>
        <CatalogFailureAlert failure={team.failure} />
      </CatalogPage>
    );
  }
  const competitionIds = [...new Set(team.value.seasons.map(({ competition }) => competition))];
  const read = await Promise.all(competitionIds.map((competition) => catalog.getCompetition(competition)));
  const competitions = new Map<string, Competition>(
    read.flatMap((competition) => (competition.ok ? [[competition.value.id, competition.value]] : [])),
  );
  return (
    <CatalogPage title={team.value.name.name} trail={[COMPETITIONS_CRUMB]}>
      <TeamNames team={team.value} />
      <section className="grid gap-3">
        <h2 className="font-display text-xl font-bold">Temporadas</h2>
        <TeamSeasonList seasons={team.value.seasons} competitions={competitions} />
      </section>
    </CatalogPage>
  );
}
