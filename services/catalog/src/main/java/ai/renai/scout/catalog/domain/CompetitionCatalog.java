// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Reads and records the competitions, seasons and matches of the catalog. */
public final class CompetitionCatalog {

  private final CatalogStore store;
  private final CatalogSyncStore syncs;
  private final IdGenerator ids;

  /**
   * Creates the catalog kept in {@code store}, which reads in {@code syncs} when each competition
   * was last synced and draws the ids of new entities from {@code ids}.
   */
  public CompetitionCatalog(CatalogStore store, CatalogSyncStore syncs, IdGenerator ids) {
    this.store = store;
    this.syncs = syncs;
    this.ids = ids;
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
   * Records {@code provided} with its seasons and matches, each under the id already linked to its
   * reference or, when there is none, under the next id, and returns the competition. Either the
   * whole competition is recorded or nothing is. What the catalog has and {@code provided} lacks
   * stays as it was.
   *
   * @throws IllegalArgumentException if the competition has a blank name or area, a season ends
   *     before it starts, a match that is not finished has a result, or a match is of a season that
   *     neither {@code provided} nor the catalog has
   * @throws IllegalStateException if a reference is already linked to another entity
   */
  public Competition record(ProvidedCompetition provided) {
    return store.atomically(() -> {
      UUID competitionId =
          store
              .competitionReferencedBy(provided.reference())
              .map(Competition::id)
              .orElseGet(ids::next);
      Competition competition = new Competition(competitionId, provided.name(), provided.area());
      store.saveCompetition(competition, provided.reference());
      for (ProvidedSeason season : provided.seasons()) {
        recordSeason(competitionId, season);
      }
      for (ProvidedMatch match : provided.matches()) {
        recordMatch(match);
      }
      return competition;
    });
  }

  private void recordSeason(UUID competition, ProvidedSeason provided) {
    UUID id = store.seasonReferencedBy(provided.reference()).map(Season::id).orElseGet(ids::next);
    store.saveSeason(
        new Season(id, competition, provided.startDate(), provided.endDate()),
        provided.reference());
  }

  private void recordMatch(ProvidedMatch provided) {
    UUID season =
        store
            .seasonReferencedBy(provided.season())
            .map(Season::id)
            .orElseThrow(() ->
                new IllegalArgumentException(
                    "match "
                        + provided.reference()
                        + " is of the unknown season "
                        + provided.season()));
    UUID id = store.matchReferencedBy(provided.reference()).map(Match::id).orElseGet(ids::next);
    store.saveMatch(
        new Match(
            id,
            season,
            provided.homeTeam(),
            provided.awayTeam(),
            provided.startsAt(),
            provided.status(),
            provided.result()),
        provided.reference());
  }
}
