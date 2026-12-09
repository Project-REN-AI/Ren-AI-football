// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Metadata } from "next";
import { catalogClient } from "../../catalog/catalog";
import { CatalogFailureAlert } from "../../components/catalog/catalog-failure";
import { CatalogPage, listingPager, requestedPage, type SearchParams } from "../../components/catalog/catalog-page";
import { CompetitionList } from "../../components/catalog/competition-list";

export const metadata: Metadata = { title: "Competições" };

export default async function CompetitionsPage({ searchParams }: { readonly searchParams: SearchParams }) {
  const page = await requestedPage(searchParams);
  const competitions = await catalogClient().listCompetitions(page.request);
  return (
    <CatalogPage title="Competições">
      {competitions.ok ? (
        <>
          <CompetitionList competitions={competitions.value.items} />
          {listingPager(page.number, competitions.value.total, (target) => `/competitions?page=${target}`)}
        </>
      ) : (
        <CatalogFailureAlert failure={competitions.failure} />
      )}
    </CatalogPage>
  );
}
