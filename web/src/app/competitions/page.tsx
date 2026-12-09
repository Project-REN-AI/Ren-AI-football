// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Metadata } from "next";
import { catalogClient, PAGE_SIZE } from "../../catalog/catalog";
import { CatalogFailureAlert } from "../../components/catalog/catalog-failure";
import { CatalogPage } from "../../components/catalog/catalog-page";
import { CompetitionList } from "../../components/catalog/competition-list";
import { Pager } from "../../components/ui/pager";
import { pageCount, pageNumber, pageRequest } from "../../domain/pagination";

export const metadata: Metadata = { title: "Competições" };

export default async function CompetitionsPage({
  searchParams,
}: {
  readonly searchParams: Promise<Record<string, string | string[] | undefined>>;
}) {
  const page = pageNumber((await searchParams)["page"]);
  const competitions = await catalogClient().listCompetitions(pageRequest(page, PAGE_SIZE));
  return (
    <CatalogPage title="Competições">
      {competitions.ok ? (
        <>
          <CompetitionList competitions={competitions.value.items} />
          <Pager
            page={page}
            pages={pageCount(competitions.value.total, PAGE_SIZE)}
            href={(target) => `/competitions?page=${target}`}
          />
        </>
      ) : (
        <CatalogFailureAlert failure={competitions.failure} />
      )}
    </CatalogPage>
  );
}
