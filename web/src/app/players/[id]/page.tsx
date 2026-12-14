// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { catalogClient } from "../../../catalog/catalog";
import { CatalogFailureAlert } from "../../../components/catalog/catalog-failure";
import { CatalogPage, COMPETITIONS_CRUMB } from "../../../components/catalog/catalog-page";
import { PlayerDetails } from "../../../components/catalog/player-details";

export default async function PlayerPage({ params }: { readonly params: Promise<{ readonly id: string }> }) {
  const { id } = await params;
  const player = await catalogClient().getPlayer(id);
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
    </CatalogPage>
  );
}
