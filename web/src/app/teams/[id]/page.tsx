// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import Link from "next/link";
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
import { SquadTable } from "../../../components/catalog/squad-table";
import { TeamNames } from "../../../components/catalog/team-names";
import { TeamSeasonList } from "../../../components/catalog/team-season-list";
import type { Competition, TeamSeason } from "../../../domain/catalog";
import { cn } from "../../../lib/cn";

function SquadSeasons({
  team,
  seasons,
  selected,
}: {
  readonly team: string;
  readonly seasons: readonly TeamSeason[];
  readonly selected: string;
}) {
  return (
    <nav aria-label="Temporadas do Elenco">
      <ul className="flex flex-wrap gap-3 text-sm">
        {seasons.map(({ id, label }) => (
          <li key={id}>
            <Link
              href={`/teams/${team}?season=${id}`}
              aria-current={id === selected ? "page" : undefined}
              className={cn(
                "tabular-nums hover:underline",
                id === selected ? "font-semibold text-foreground" : "text-muted-foreground",
              )}
            >
              {label}
            </Link>
          </li>
        ))}
      </ul>
    </nav>
  );
}

async function Squad({
  team,
  seasons,
  searchParams,
}: {
  readonly team: string;
  readonly seasons: readonly TeamSeason[];
  readonly searchParams: SearchParams;
}) {
  const [{ season }, page] = await Promise.all([searchParams, requestedPage(searchParams)]);
  const selected = typeof season === "string" ? season : seasons[0]?.id;
  if (selected === undefined) return null;
  const squad = await catalogClient().listTeamSquad(team, selected, page.request);
  return (
    <CatalogSection title="Elenco">
      <SquadSeasons team={team} seasons={seasons} selected={selected} />
      {squad.ok ? (
        <>
          <SquadTable squad={squad.value} />
          {listingPager(page.number, squad.value.total, (target) => `/teams/${team}?season=${selected}&page=${target}`)}
        </>
      ) : (
        <CatalogFailureAlert failure={squad.failure} />
      )}
    </CatalogSection>
  );
}

export default async function TeamPage({
  params,
  searchParams,
}: {
  readonly params: Promise<{ readonly id: string }>;
  readonly searchParams: SearchParams;
}) {
  const { id } = await params;
  const catalog = catalogClient();
  const team = await catalog.getTeam(id);
  if (!team.ok) {
    return (
      <CatalogPage title="Time" trail={[COMPETITIONS_CRUMB]}>
        <CatalogFailureAlert failure={team.failure} />
      </CatalogPage>
    );
  }
  const competitionIds = [...new Set(team.value.seasons.map(({ competition }) => competition))];
  const [read, squad] = await Promise.all([
    Promise.all(competitionIds.map((competition) => catalog.getCompetition(competition))),
    Squad({ team: id, seasons: team.value.seasons, searchParams }),
  ]);
  const competitions = new Map<string, Competition>(
    read.flatMap((competition) => (competition.ok ? [[competition.value.id, competition.value]] : [])),
  );
  const unread = read.find((competition) => !competition.ok);
  return (
    <CatalogPage title={team.value.name.name} trail={[COMPETITIONS_CRUMB]}>
      <TeamNames team={team.value} />
      <CatalogSection title="Temporadas">
        {unread === undefined || unread.ok ? null : <CatalogFailureAlert failure={unread.failure} />}
        <TeamSeasonList seasons={team.value.seasons} competitions={competitions} />
      </CatalogSection>
      {squad}
    </CatalogPage>
  );
}
