// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { catalogClient } from "../../../catalog/catalog";
import { CatalogFailureAlert } from "../../../components/catalog/catalog-failure";
import { CatalogPage } from "../../../components/catalog/catalog-page";
import { MatchDetails } from "../../../components/catalog/match-details";
import type { Crumb } from "../../../components/ui/breadcrumb";

const COMPETITIONS: Crumb = { label: "Competições", href: "/competitions" };

export default async function MatchPage({ params }: { readonly params: Promise<{ readonly id: string }> }) {
  const { id } = await params;
  const catalog = catalogClient();
  const match = await catalog.getMatch(id);
  if (!match.ok) {
    return (
      <CatalogPage title="Partida" trail={[COMPETITIONS]}>
        <CatalogFailureAlert failure={match.failure} />
      </CatalogPage>
    );
  }
  const season = await catalog.getSeason(match.value.season);
  const competition = season.ok ? await catalog.getCompetition(season.value.competition) : null;
  const trail: Crumb[] = [COMPETITIONS];
  if (season.ok && competition?.ok === true) {
    trail.push({ label: competition.value.name, href: `/competitions/${competition.value.id}` });
  }
  if (season.ok) trail.push({ label: season.value.label, href: `/seasons/${season.value.id}` });
  return (
    <CatalogPage title="Partida" trail={trail}>
      <MatchDetails match={match.value} />
    </CatalogPage>
  );
}
