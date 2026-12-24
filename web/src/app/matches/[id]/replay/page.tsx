// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { catalogClient } from "../../../../catalog/catalog";
import { CatalogPage, COMPETITIONS_CRUMB } from "../../../../components/catalog/catalog-page";
import { matchTrail } from "../../../../components/catalog/match-trail";
import { ReplayScreen } from "../../../../components/replay/replay-screen";
import { FailureAlert } from "../../../../components/ui/failure-alert";
import { liveApiUrl } from "../../../../live/live";

export default async function ReplayPage({ params }: { readonly params: Promise<{ readonly id: string }> }) {
  const { id } = await params;
  const catalog = catalogClient();
  const match = await catalog.getMatch(id);
  if (!match.ok) {
    return (
      <CatalogPage title="Replay" trail={[COMPETITIONS_CRUMB]}>
        <FailureAlert failure={match.failure} />
      </CatalogPage>
    );
  }
  const { homeTeam, awayTeam } = match.value;
  const trail = [...(await matchTrail(catalog, match.value)), { label: "Partida", href: `/matches/${match.value.id}` }];
  return (
    <CatalogPage title="Replay" trail={trail}>
      <ReplayScreen liveUrl={liveApiUrl()} match={match.value.id} homeTeam={homeTeam.name} awayTeam={awayTeam.name} />
    </CatalogPage>
  );
}
