// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { catalogClient } from "../../../catalog/catalog";
import { CatalogPage, COMPETITIONS_CRUMB } from "../../../components/catalog/catalog-page";
import { MatchDetails } from "../../../components/catalog/match-details";
import { matchTrail } from "../../../components/catalog/match-trail";
import { ReplayButton } from "../../../components/replay/replay-button";
import { FailureAlert } from "../../../components/ui/failure-alert";
import { liveApiUrl } from "../../../live/live";

export default async function MatchPage({ params }: { readonly params: Promise<{ readonly id: string }> }) {
  const { id } = await params;
  const catalog = catalogClient();
  const match = await catalog.getMatch(id);
  if (!match.ok) {
    return (
      <CatalogPage title="Partida" trail={[COMPETITIONS_CRUMB]}>
        <FailureAlert failure={match.failure} />
      </CatalogPage>
    );
  }
  return (
    <CatalogPage title="Partida" trail={await matchTrail(catalog, match.value)}>
      <MatchDetails match={match.value} />
      <ReplayButton liveUrl={liveApiUrl()} match={match.value.id} />
    </CatalogPage>
  );
}
