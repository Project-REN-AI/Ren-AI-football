// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Reads and records the competitions, seasons, teams and matches of the catalog, and reads its
 * players and squads. Each change it commits is told, after the commit, as {@link CatalogChanged}.
 */
public final class CompetitionCatalog {

  private static final int ENTITIES_PER_READ = 200;

  private final CatalogStore store;
  private final CatalogSyncStore syncs;
  private final IdGenerator ids;
  private final Clock clock;
  private final CatalogChangedHandler changeHandler;

  /**
   * Creates the catalog kept in {@code store}, which reads in {@code syncs} when each competition
   * was last synced, draws the ids of new entities from {@code ids}, dates the names of the teams
   * by {@code clock} and hands each {@link CatalogChanged} to {@code changeHandler}.
   */
  public CompetitionCatalog(
      CatalogStore store,
      CatalogSyncStore syncs,
      IdGenerator ids,
      Clock clock,
      CatalogChangedHandler changeHandler) {
    this.store = store;
    this.syncs = syncs;
    this.ids = ids;
    this.clock = clock;
    this.changeHandler = changeHandler;
  }

  /** Returns the page {@code request} asks for of every competition, by name and then by id. */
  public Page<Competition> competitions(PageRequest request) {
    return store.competitions(request);
  }

  /**
   * Returns the competition with {@code id}.
   *
   * @throws CompetitionNotFoundError if no competition has {@code id}
   */
  public Competition competition(UUID id) {
    return store.competition(id).orElseThrow(() -> new CompetitionNotFoundError(id));
  }

  /**
   * Returns the page {@code request} asks for of the seasons of the competition with the id {@code
   * competition}, the one that starts last first.
   *
   * @throws CompetitionNotFoundError if no competition has the id {@code competition}
   */
  public Page<Season> seasons(UUID competition, PageRequest request) {
    competition(competition);
    return store.seasons(competition, request);
  }

  /**
   * Returns the season with {@code id}.
   *
   * @throws SeasonNotFoundError if no season has {@code id}
   */
  public Season season(UUID id) {
    return store.season(id).orElseThrow(() -> new SeasonNotFoundError(id));
  }

  /**
   * Returns when the seasons of the competition with the id {@code competition} were last updated:
   * the end of the last Catalog Sync that synced it, or empty when none did.
   */
  public Optional<Instant> updatedAt(UUID competition) {
    return syncs.lastSynced(competition);
  }

  /**
   * Tells, as {@link CatalogChanged}, that when the competition with the id {@code competition} was
   * last updated changed, which the competition and each of its seasons show, once the end of a
   * Catalog Sync that synced it is committed.
   */
  public void updatedAtChanged(UUID competition) {
    List<CatalogChanged> changed = new ArrayList<>();
    changed.add(CatalogChanged.competition(competition));
    Page<Season> page;
    int offset = 0;
    do {
      page = store.seasons(competition, new PageRequest(offset, ENTITIES_PER_READ));
      page.items().forEach(season -> changed.add(CatalogChanged.season(season.id(), competition)));
      offset += ENTITIES_PER_READ;
    } while (offset < page.total());
    changeHandler.handle(changed);
  }

  /**
   * Returns the page {@code request} asks for of the matches of the season with the id {@code
   * season}, by the instant they start.
   *
   * @throws SeasonNotFoundError if no season has the id {@code season}
   */
  public Page<Match> matches(UUID season, PageRequest request) {
    season(season);
    return store.matches(season, request);
  }

  /**
   * Returns the match with {@code id}.
   *
   * @throws MatchNotFoundError if no match has {@code id}
   */
  public Match match(UUID id) {
    return store.match(id).orElseThrow(() -> new MatchNotFoundError(id));
  }

  /**
   * Returns the page {@code request} asks for of the teams that play in the season with the id
   * {@code season}, by their current name.
   *
   * @throws SeasonNotFoundError if no season has the id {@code season}
   */
  public Page<Team> teams(UUID season, PageRequest request) {
    season(season);
    return store.teams(season, request);
  }

  /**
   * Returns the team with {@code id}.
   *
   * @throws TeamNotFoundError if no team has {@code id}
   */
  public Team team(UUID id) {
    return store.team(id).orElseThrow(() -> new TeamNotFoundError(id));
  }

  /**
   * Returns every season the team with the id {@code team} plays in, the one that starts last
   * first.
   *
   * @throws TeamNotFoundError if no team has the id {@code team}
   */
  public List<Season> seasonsOf(UUID team) {
    team(team);
    return store.seasonsOf(team);
  }

  /**
   * Returns the player with {@code id}.
   *
   * @throws PlayerNotFoundError if no player has {@code id}
   */
  public Player player(UUID id) {
    return store.player(id).orElseThrow(() -> new PlayerNotFoundError(id));
  }

  /**
   * Returns the page {@code request} asks for of the squad memberships of the team with the id
   * {@code team} in the season with the id {@code season}, by the name of the player.
   *
   * @throws TeamNotFoundError if no team has the id {@code team}
   * @throws SeasonNotFoundError if no season has the id {@code season}
   */
  public Page<SquadMembership> squad(UUID team, UUID season, PageRequest request) {
    team(team);
    season(season);
    return store.squad(team, season, request);
  }

  /**
   * Returns the page {@code request} asks for of the squad memberships of the player with the id
   * {@code player}, the season that starts last first, then by the current name of the team.
   *
   * @throws PlayerNotFoundError if no player has the id {@code player}
   */
  public Page<PlayerSquadMembership> playerSquads(UUID player, PageRequest request) {
    player(player);
    return store.playerSquads(player, request);
  }

  /**
   * Records {@code provided} with its seasons, teams and matches, each under the id already linked
   * to its reference or, when there is none, under the next id, and returns the competition. Either
   * the whole competition is recorded or nothing is. What the catalog has and {@code provided}
   * lacks stays as it was. Each team of a match plays in the season of the match; a team whose name
   * differs from its current one is renamed at the instant the clock tells, which ends the current
   * name. Once the competition is committed, each entity recorded is told as {@link
   * CatalogChanged}, and so are each season a renamed team plays in and each of its matches there
   * that starts once its former name started, and each player in a squad of a renamed team or of a
   * season recorded with other dates.
   *
   * @throws IllegalArgumentException if the competition has a blank name or area, a season ends
   *     before it starts, a match that is not finished has a result, or a match is of a season that
   *     neither {@code provided} nor the catalog has
   * @throws IllegalStateException if a reference is already linked to another entity
   */
  public Competition record(ProvidedCompetition provided) {
    Instant now = clock.now();
    List<CatalogChanged> recorded = new ArrayList<>();
    Competition committed =
        store.atomically(() -> {
          recorded.clear();
          UUID competitionId =
              store
                  .competitionReferencedBy(provided.reference())
                  .map(Competition::id)
                  .orElseGet(ids::next);
          Competition competition =
              new Competition(competitionId, provided.name(), provided.area());
          store.saveCompetition(competition, provided.reference());
          recorded.add(CatalogChanged.competition(competitionId));
          for (ProvidedSeason season : provided.seasons()) {
            recordSeason(competitionId, season, recorded);
          }
          Map<ExternalReference, UUID> teams = new HashMap<>();
          for (ProvidedMatch match : provided.matches()) {
            recordMatch(match, teams, now, recorded);
          }
          return competition;
        });
    changeHandler.handle(recorded);
    return committed;
  }

  private void recordSeason(
      UUID competition, ProvidedSeason provided, List<CatalogChanged> recorded) {
    Optional<Season> saved = store.seasonReferencedBy(provided.reference());
    UUID id = saved.map(Season::id).orElseGet(ids::next);
    Season season = new Season(id, competition, provided.startDate(), provided.endDate());
    saved
        .filter(existing -> !existing.equals(season))
        .ifPresent(existing ->
            forEachTeam(id, team -> recorded.addAll(squadPlayerChanges(team.id(), id))));
    store.saveSeason(season, provided.reference());
    recorded.add(CatalogChanged.season(id, competition));
  }

  private void recordMatch(
      ProvidedMatch provided,
      Map<ExternalReference, UUID> teams,
      Instant now,
      List<CatalogChanged> recorded) {
    Season season =
        store
            .seasonReferencedBy(provided.season())
            .orElseThrow(() ->
                new IllegalArgumentException(
                    "match "
                        + provided.reference()
                        + " is of the unknown season "
                        + provided.season()));
    UUID homeTeam = recordTeam(provided.homeTeam(), teams, now, recorded);
    UUID awayTeam = recordTeam(provided.awayTeam(), teams, now, recorded);
    store.addTeamToSeason(season.id(), homeTeam);
    store.addTeamToSeason(season.id(), awayTeam);
    recorded.add(CatalogChanged.team(homeTeam, season.id(), season.competition()));
    recorded.add(CatalogChanged.team(awayTeam, season.id(), season.competition()));
    UUID id = store.matchReferencedBy(provided.reference()).map(Match::id).orElseGet(ids::next);
    store.saveMatch(
        new Match(
            id,
            season.id(),
            homeTeam,
            awayTeam,
            provided.startsAt(),
            provided.status(),
            provided.result()),
        provided.reference());
    recorded.add(CatalogChanged.match(id, season.id(), season.competition()));
  }

  private UUID recordTeam(
      ProvidedTeam provided,
      Map<ExternalReference, UUID> teams,
      Instant now,
      List<CatalogChanged> recorded) {
    UUID known = teams.get(provided.reference());
    if (known != null) {
      return known;
    }
    Optional<Team> saved = store.teamReferencedBy(provided.reference());
    Team team =
        saved
            .map(existing -> existing.renamed(provided.name(), now))
            .orElseGet(() -> Team.named(ids.next(), provided.name(), now));
    saved
        .filter(existing -> !existing.equals(team))
        .ifPresent(existing -> recordRenaming(existing, recorded));
    store.saveTeam(team, provided.reference());
    teams.put(provided.reference(), team.id());
    return team.id();
  }

  private void recordRenaming(Team renamed, List<CatalogChanged> recorded) {
    Instant changedFrom = renamed.currentName().since();
    for (Season season : store.seasonsOf(renamed.id())) {
      recorded.add(CatalogChanged.team(renamed.id(), season.id(), season.competition()));
      recorded.addAll(squadPlayerChanges(renamed.id(), season.id()));
      forEachMatch(
          season.id(),
          match -> {
            if (!match.startsAt().isBefore(changedFrom)
                && (match.homeTeam().equals(renamed.id())
                    || match.awayTeam().equals(renamed.id()))) {
              recorded.add(CatalogChanged.match(match.id(), season.id(), season.competition()));
            }
          });
    }
  }

  private List<CatalogChanged> squadPlayerChanges(UUID team, UUID season) {
    List<CatalogChanged> changes = new ArrayList<>();
    Page<SquadMembership> page;
    int offset = 0;
    do {
      page = store.squad(team, season, new PageRequest(offset, ENTITIES_PER_READ));
      page.items()
          .forEach(membership -> changes.add(CatalogChanged.player(membership.player().id())));
      offset += ENTITIES_PER_READ;
    } while (offset < page.total());
    return changes;
  }

  private void forEachTeam(UUID season, Consumer<Team> action) {
    Page<Team> page;
    int offset = 0;
    do {
      page = store.teams(season, new PageRequest(offset, ENTITIES_PER_READ));
      page.items().forEach(action);
      offset += ENTITIES_PER_READ;
    } while (offset < page.total());
  }

  private void forEachMatch(UUID season, Consumer<Match> action) {
    Page<Match> page;
    int offset = 0;
    do {
      page = store.matches(season, new PageRequest(offset, ENTITIES_PER_READ));
      page.items().forEach(action);
      offset += ENTITIES_PER_READ;
    } while (offset < page.total());
  }
}
