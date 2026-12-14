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
import { PlayerDetails } from "../../../components/catalog/player-details";
import { PlayerSquadTable } from "../../../components/catalog/player-squad-table";

async function Squads({ player, searchParams }: { readonly player: string; readonly searchParams: SearchParams }) {
  const page = await requestedPage(searchParams);
  const squads = await catalogClient().listPlayerSquads(player, page.request);
  return (
    <CatalogSection title="Elencos">
      {squads.ok ? (
        <>
          <PlayerSquadTable squads={squads.value} />
          {listingPager(page.number, squads.value.total, (target) => `/players/${player}?page=${target}`)}
        </>
      ) : (
        <CatalogFailureAlert failure={squads.failure} />
      )}
    </CatalogSection>
  );
}

export default async function PlayerPage({
  params,
  searchParams,
}: {
  readonly params: Promise<{ readonly id: string }>;
  readonly searchParams: SearchParams;
}) {
  const { id } = await params;
  const [player, squads] = await Promise.all([catalogClient().getPlayer(id), Squads({ player: id, searchParams })]);
  if (!player.ok) {
    return (
      <CatalogPage title="Jogador" trail={[COMPETITIONS_CRUMB]}>
        <CatalogFailureAlert failure={player.failure} />
      </CatalogPage>
    );
  }
  return (
    <CatalogPage title={player.value.name} trail={[COMPETITIONS_CRUMB]}>
      <PlayerDetails player={player.value} />
      {squads}
    </CatalogPage>
  );
}
