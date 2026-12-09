// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { catalogClient, PAGE_SIZE } from "../../../catalog/catalog";
import { CatalogFailureAlert } from "../../../components/catalog/catalog-failure";
import { CatalogPage } from "../../../components/catalog/catalog-page";
import { SeasonList } from "../../../components/catalog/season-list";
import { Pager } from "../../../components/ui/pager";
import { pageCount, pageNumber, pageRequest } from "../../../domain/pagination";

const COMPETITIONS = [{ label: "Competições", href: "/competitions" }];

export default async function CompetitionPage({
  params,
  searchParams,
}: {
  readonly params: Promise<{ readonly id: string }>;
  readonly searchParams: Promise<Record<string, string | string[] | undefined>>;
}) {
  const { id } = await params;
  const page = pageNumber((await searchParams)["page"]);
  const catalog = catalogClient();
  const [competition, seasons] = await Promise.all([
    catalog.getCompetition(id),
    catalog.listCompetitionSeasons(id, pageRequest(page, PAGE_SIZE)),
  ]);
  if (!competition.ok) {
    return (
      <CatalogPage title="Competição" trail={COMPETITIONS}>
        <CatalogFailureAlert failure={competition.failure} />
      </CatalogPage>
    );
  }
  return (
    <CatalogPage title={competition.value.name} trail={COMPETITIONS}>
      <p className="text-sm text-muted-foreground">{competition.value.area}</p>
      {seasons.ok ? (
        <>
          <SeasonList seasons={seasons.value.items} />
          <Pager
            page={page}
            pages={pageCount(seasons.value.total, PAGE_SIZE)}
            href={(target) => `/competitions/${id}?page=${target}`}
          />
        </>
      ) : (
        <CatalogFailureAlert failure={seasons.failure} />
      )}
    </CatalogPage>
  );
}
