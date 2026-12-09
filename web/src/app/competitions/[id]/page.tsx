// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { catalogClient } from "../../../catalog/catalog";
import { CatalogFailureAlert } from "../../../components/catalog/catalog-failure";
import {
  CatalogPage,
  COMPETITIONS_CRUMB,
  listingPager,
  requestedPage,
  type SearchParams,
} from "../../../components/catalog/catalog-page";
import { SeasonList } from "../../../components/catalog/season-list";

export default async function CompetitionPage({
  params,
  searchParams,
}: {
  readonly params: Promise<{ readonly id: string }>;
  readonly searchParams: SearchParams;
}) {
  const [{ id }, page] = await Promise.all([params, requestedPage(searchParams)]);
  const catalog = catalogClient();
  const [competition, seasons] = await Promise.all([
    catalog.getCompetition(id),
    catalog.listCompetitionSeasons(id, page.request),
  ]);
  if (!competition.ok) {
    return (
      <CatalogPage title="Competição" trail={[COMPETITIONS_CRUMB]}>
        <CatalogFailureAlert failure={competition.failure} />
      </CatalogPage>
    );
  }
  return (
    <CatalogPage title={competition.value.name} trail={[COMPETITIONS_CRUMB]}>
      <p className="text-sm text-muted-foreground">{competition.value.area}</p>
      {seasons.ok ? (
        <>
          <SeasonList seasons={seasons.value.items} />
          {listingPager(page.number, seasons.value.total, (target) => `/competitions/${id}?page=${target}`)}
        </>
      ) : (
        <CatalogFailureAlert failure={seasons.failure} />
      )}
    </CatalogPage>
  );
}
