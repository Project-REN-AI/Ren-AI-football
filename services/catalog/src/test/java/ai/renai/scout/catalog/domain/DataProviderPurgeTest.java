// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ai.renai.scout.catalog.domain.CatalogCache.Miss;
import ai.renai.scout.catalog.domain.CatalogCache.Owner;
import ai.renai.scout.catalog.domain.CatalogChanged.Entity;
import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeCatalogLock;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DataProviderPurgeTest {

  private static final String FOOTBALL_DATA = "football-data";
  private static final String STATSBOMB = "statsbomb";
  private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
  private static final Competition PREMIER_LEAGUE =
      new Competition(
          UUID.fromString("01900000-0000-7000-8000-000000000001"), "Premier League", "England");
  private static final Season SEASON_2025 =
      new Season(
          UUID.fromString("01900000-0000-7000-8000-000000000011"),
          PREMIER_LEAGUE.id(),
          LocalDate.parse("2025-08-15"),
          LocalDate.parse("2026-05-24"));
  private static final Team ARSENAL =
      Team.named(UUID.fromString("01900000-0000-7000-8000-000000000031"), "Arsenal", NOW);
  private static final Team CHELSEA =
      Team.named(UUID.fromString("01900000-0000-7000-8000-000000000032"), "Chelsea", NOW);
  private static final Team FULHAM =
      Team.named(UUID.fromString("01900000-0000-7000-8000-000000000033"), "Fulham", NOW);
  private static final Match OPENING_MATCH = match("01900000-0000-7000-8000-000000000021");
  private static final Match RETURN_MATCH = match("01900000-0000-7000-8000-000000000022");
  private static final Player SAKA =
      new Player(UUID.fromString("01900000-0000-7000-8000-000000000041"), "Saka", null, null);

  private final FakeCatalogStore store = new FakeCatalogStore();
  private final FakeClock clock = new FakeClock(NOW);
  private final FakeCatalogCache cache = new FakeCatalogCache(clock);
  private final FakeCatalogLock lock = new FakeCatalogLock(clock);
  private final DataProviderPurge purge =
      new DataProviderPurge(
          store,
          lock,
          clock,
          new FakeIdGenerator(),
          new CatalogChangedHandler(cache),
          Set.of(FOOTBALL_DATA, STATSBOMB));

  @Test
  void deletesWhatOnlyTheDataProviderKnowsAndUnlinksWhatAnotherAlsoKnows() {
    saveTheSeasonFromFootballData();
    store.saveTeam(FULHAM, new ExternalReference(FOOTBALL_DATA, "63"));
    store.saveTeam(FULHAM, new ExternalReference(STATSBOMB, "63"));

    PurgeOutcome outcome = purge.purge(FOOTBALL_DATA);

    assertThat(outcome)
        .isEqualTo(
            new PurgeOutcome(
                FOOTBALL_DATA,
                Map.of(
                    Entity.COMPETITION,
                    1,
                    Entity.SEASON,
                    1,
                    Entity.TEAM,
                    2,
                    Entity.PLAYER,
                    1,
                    Entity.MATCH,
                    2),
                Map.of(Entity.TEAM, 1)));
  }

  @Test
  void keepsUnlinkedWhatTheMatchAnotherDataProviderKnowsNeeds() {
    saveTheSeasonFromFootballData();
    store.saveMatch(OPENING_MATCH, new ExternalReference(STATSBOMB, "3869685"));

    purge.purge(FOOTBALL_DATA);

    assertThat(
            List.of(
                store.match(OPENING_MATCH.id()).isPresent(),
                store.match(RETURN_MATCH.id()).isPresent(),
                store.season(SEASON_2025.id()).isPresent(),
                store.team(ARSENAL.id()).isPresent(),
                store.competition(PREMIER_LEAGUE.id()).isPresent(),
                store.referencedIn(FOOTBALL_DATA)))
        .containsExactly(true, false, true, true, true, List.of());
  }

  @Test
  void evictsTheReadsOfWhatItDeletedOnceCommitted() {
    saveTheSeasonFromFootballData();
    for (Owner owner :
        List.of(
            Owner.competitions(),
            Owner.of(Entity.COMPETITION, PREMIER_LEAGUE.id()),
            Owner.of(Entity.SEASON, SEASON_2025.id()),
            Owner.of(Entity.TEAM, ARSENAL.id()),
            Owner.of(Entity.MATCH, OPENING_MATCH.id()),
            Owner.of(Entity.PLAYER, SAKA.id()))) {
      cache.fill((Miss) cache.lookup(owner, owner.name()), "{}");
    }

    purge.purge(FOOTBALL_DATA);

    assertThat(cache.size()).isZero();
  }

  @Test
  void evictsTheSquadOfTheTeamItKeepsWhenItDeletesThePlayer() {
    saveTheSeasonFromFootballData();
    store.saveTeam(ARSENAL, new ExternalReference(STATSBOMB, "1"));
    store.saveSeason(SEASON_2025, new ExternalReference(STATSBOMB, "317"));
    store.saveMatch(OPENING_MATCH, new ExternalReference(STATSBOMB, "3869685"));
    Owner arsenal = Owner.of(Entity.TEAM, ARSENAL.id());
    cache.fill((Miss) cache.lookup(arsenal, "squad"), "{}");

    purge.purge(FOOTBALL_DATA);

    assertThat(cache.size()).isZero();
  }

  @Test
  void unknownDataProviderPurgesNothingAndLeavesTheLockFree() {
    saveTheSeasonFromFootballData();

    Throwable thrown = catchThrowable(() -> purge.purge("opta"));

    assertThat(
            List.of(
                thrown instanceof UnknownDataProviderError,
                lock.held(),
                store.competition(PREMIER_LEAGUE.id())))
        .containsExactly(true, false, Optional.of(PREMIER_LEAGUE));
  }

  @Test
  void purgeWhileAnotherHoldsTheLockPurgesNothing() {
    saveTheSeasonFromFootballData();
    lock.acquire(UUID.fromString("01900000-0000-7000-8000-0000000000ff"));

    Throwable thrown = catchThrowable(() -> purge.purge(FOOTBALL_DATA));

    assertThat(
            List.of(
                thrown instanceof CatalogSyncInProgressError,
                store.competition(PREMIER_LEAGUE.id())))
        .containsExactly(true, Optional.of(PREMIER_LEAGUE));
  }

  @Test
  void releasesTheLockOnceThePurgeEnds() {
    saveTheSeasonFromFootballData();

    purge.purge(FOOTBALL_DATA);

    assertThat(lock.held()).isFalse();
  }

  private void saveTheSeasonFromFootballData() {
    store.saveCompetition(PREMIER_LEAGUE, new ExternalReference(FOOTBALL_DATA, "2021"));
    store.saveSeason(SEASON_2025, new ExternalReference(FOOTBALL_DATA, "2403"));
    store.saveTeam(ARSENAL, new ExternalReference(FOOTBALL_DATA, "57"));
    store.saveTeam(CHELSEA, new ExternalReference(FOOTBALL_DATA, "61"));
    store.addTeamToSeason(SEASON_2025.id(), ARSENAL.id());
    store.addTeamToSeason(SEASON_2025.id(), CHELSEA.id());
    store.saveMatch(OPENING_MATCH, new ExternalReference(FOOTBALL_DATA, "537785"));
    store.saveMatch(RETURN_MATCH, new ExternalReference(FOOTBALL_DATA, "537788"));
    store.savePlayer(SAKA, new ExternalReference(FOOTBALL_DATA, "7784"));
    store.saveSquadMembership(new SquadMembership(SAKA, ARSENAL.id(), SEASON_2025.id(), 7, null));
  }

  private static Match match(String id) {
    return new Match(
        UUID.fromString(id),
        SEASON_2025.id(),
        ARSENAL.id(),
        CHELSEA.id(),
        Instant.parse("2025-08-17T15:30:00Z"),
        MatchStatus.SCHEDULED,
        null);
  }
}
