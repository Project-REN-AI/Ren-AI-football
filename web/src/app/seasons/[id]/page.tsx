// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { catalogClient } from "../../../catalog/catalog";
import { CatalogFailureAlert } from "../../../components/catalog/catalog-failure";
import {
  CatalogPage,
  CatalogSection,
  COMPETITIONS_CRUMB,
  listingPager,
  requestedPage,
  type SearchParams,
} from "../../../components/catalog/catalog-page";
import { MatchTable } from "../../../components/catalog/match-table";
import { TeamList } from "../../../components/catalog/team-list";
import { MAX_PAGE_LIMIT } from "../../../domain/catalog";
import { formatInstant } from "../../../domain/catalog-format";

export default async function SeasonPage({
  params,
  searchParams,
}: {
  readonly params: Promise<{ readonly id: string }>;
  readonly searchParams: SearchParams;
}) {
  const [{ id }, page] = await Promise.all([params, requestedPage(searchParams)]);
  const catalog = catalogClient();
  const season = await catalog.getSeason(id);
  if (!season.ok) {
    return (
      <CatalogPage title="Temporada" trail={[COMPETITIONS_CRUMB]}>
        <CatalogFailureAlert failure={season.failure} />
      </CatalogPage>
    );
  }
  const { competition: competitionId, label, updatedAt } = season.value;
  const [competition, matches, teams] = await Promise.all([
    catalog.getCompetition(competitionId),
    catalog.listSeasonMatches(id, page.request),
    catalog.listSeasonTeams(id, { offset: 0, limit: MAX_PAGE_LIMIT }),
  ]);
  const name = competition.ok ? competition.value.name : null;
  return (
    <CatalogPage
      title={name === null ? `Temporada ${label}` : `${name} ${label}`}
      trail={
        name === null
          ? [COMPETITIONS_CRUMB]
          : [COMPETITIONS_CRUMB, { label: name, href: `/competitions/${competitionId}` }]
      }
    >
      <p className="text-sm text-muted-foreground">
        {updatedAt === undefined ? "Ainda sem atualização" : `Atualizado em ${formatInstant(updatedAt)}`}
      </p>
      <CatalogSection title="Partidas">
        {matches.ok ? (
          <>
            <MatchTable matches={matches.value.items} />
            {listingPager(page.number, matches.value.total, (target) => `/seasons/${id}?page=${target}`)}
          </>
        ) : (
          <CatalogFailureAlert failure={matches.failure} />
        )}
      </CatalogSection>
      <CatalogSection title="Times">
        {teams.ok ? <TeamList teams={teams.value} /> : <CatalogFailureAlert failure={teams.failure} />}
      </CatalogSection>
    </CatalogPage>
  );
}
