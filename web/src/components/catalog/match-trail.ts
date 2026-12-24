// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { CatalogClient } from "../../catalog/catalog-client";
import type { Match } from "../../domain/catalog";
import type { Crumb } from "../ui/breadcrumb";
import { COMPETITIONS_CRUMB } from "./catalog-page";

/** The trail to a Match: the Competitions, its Competition and its Season; without the ones the catalog cannot answer. */
export async function matchTrail(catalog: CatalogClient, match: Match): Promise<readonly Crumb[]> {
  const season = await catalog.getSeason(match.season);
  if (!season.ok) return [COMPETITIONS_CRUMB];
  const competition = await catalog.getCompetition(season.value.competition);
  return [
    COMPETITIONS_CRUMB,
    ...(competition.ok ? [{ label: competition.value.name, href: `/competitions/${competition.value.id}` }] : []),
    { label: season.value.label, href: `/seasons/${season.value.id}` },
  ];
}
