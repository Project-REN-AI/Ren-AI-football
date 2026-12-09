// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { catalogClient, PAGE_SIZE } from "../../../catalog/catalog";
import { CatalogFailureAlert } from "../../../components/catalog/catalog-failure";
import { CatalogPage } from "../../../components/catalog/catalog-page";
import { MatchTable } from "../../../components/catalog/match-table";
import { Pager } from "../../../components/ui/pager";
import { formatInstant } from "../../../domain/catalog-format";
import { pageCount, pageNumber, pageRequest } from "../../../domain/pagination";

const COMPETITIONS = { label: "Competições", href: "/competitions" };

export default async function SeasonPage({
  params,
  searchParams,
}: {
  readonly params: Promise<{ readonly id: string }>;
  readonly searchParams: Promise<Record<string, string | string[] | undefined>>;
}) {
  const { id } = await params;
  const page = pageNumber((await searchParams)["page"]);
  const catalog = catalogClient();
  const season = await catalog.getSeason(id);
  if (!season.ok) {
    return (
      <CatalogPage title="Temporada" trail={[COMPETITIONS]}>
        <CatalogFailureAlert failure={season.failure} />
      </CatalogPage>
    );
  }
  const { competition: competitionId, label, updatedAt } = season.value;
  const [competition, matches] = await Promise.all([
    catalog.getCompetition(competitionId),
    catalog.listSeasonMatches(id, pageRequest(page, PAGE_SIZE)),
  ]);
  const name = competition.ok ? competition.value.name : null;
  return (
    <CatalogPage
      title={name === null ? `Temporada ${label}` : `${name} ${label}`}
      trail={name === null ? [COMPETITIONS] : [COMPETITIONS, { label: name, href: `/competitions/${competitionId}` }]}
    >
      <p className="text-sm text-muted-foreground">
        {updatedAt === undefined ? "Ainda sem atualização" : `Atualizado em ${formatInstant(updatedAt)}`}
      </p>
      {matches.ok ? (
        <>
          <MatchTable matches={matches.value.items} />
          <Pager
            page={page}
            pages={pageCount(matches.value.total, PAGE_SIZE)}
            href={(target) => `/seasons/${id}?page=${target}`}
          />
        </>
      ) : (
        <CatalogFailureAlert failure={matches.failure} />
      )}
    </CatalogPage>
  );
}
