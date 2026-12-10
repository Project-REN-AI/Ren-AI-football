// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { catalogClient } from "../../../catalog/catalog";
import { CatalogFailureAlert } from "../../../components/catalog/catalog-failure";
import { CatalogPage, CatalogSection, COMPETITIONS_CRUMB } from "../../../components/catalog/catalog-page";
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
  const unread = read.find((competition) => !competition.ok);
  return (
    <CatalogPage title={team.value.name.name} trail={[COMPETITIONS_CRUMB]}>
      <TeamNames team={team.value} />
      <CatalogSection title="Temporadas">
        {unread === undefined || unread.ok ? null : <CatalogFailureAlert failure={unread.failure} />}
        <TeamSeasonList seasons={team.value.seasons} competitions={competitions} />
      </CatalogSection>
    </CatalogPage>
  );
}
