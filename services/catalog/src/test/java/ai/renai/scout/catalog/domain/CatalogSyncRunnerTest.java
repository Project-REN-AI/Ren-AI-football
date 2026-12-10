// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;

import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeCatalogLock;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeDataProvider;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class CatalogSyncRunnerTest {

  private static final String PL = "PL";
  private static final String FOOTBALL_DATA = "football-data";
  private static final String BL1 = "BL1";
  private static final String SA = "SA";
  private static final String PREMIER_LEAGUE_NAME = "Premier League";
  private static final String ENGLAND = "England";
  private static final String MISSING_CREDENTIALS = "missing-credentials";
  private static final UUID SYNC_ID = UUID.fromString("01900000-0000-7000-8000-000000000001");
  private static final UUID SECOND_ID = UUID.fromString("01900000-0000-7000-8000-000000000002");
  private static final UUID THIRD_ID = UUID.fromString("01900000-0000-7000-8000-000000000003");
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  private static final ProvidedCompetition PREMIER_LEAGUE =
      new ProvidedCompetition(
          new ExternalReference(FOOTBALL_DATA, "2021"),
          PREMIER_LEAGUE_NAME,
          ENGLAND,
          List.of(),
          List.of());
  private static final ProvidedCompetition BUNDESLIGA =
      new ProvidedCompetition(
          new ExternalReference(FOOTBALL_DATA, "2002"),
          "Bundesliga",
          "Germany",
          List.of(),
          List.of());
  private static final List<CompetitionOutcome> SYNCED_PL =
      List.of(new CompetitionOutcome(PL, CompetitionOutcome.Status.SYNCED, null, SECOND_ID));
  private static final PageRequest FIRST_PAGE = new PageRequest(0, 50);
  private static final UUID OTHER_REPLICA = UUID.fromString("01900000-0000-7000-8000-0000000000ff");
  private static final UUID THIRD_REPLICA = UUID.fromString("01900000-0000-7000-8000-0000000000fe");
  private static final String LOCK_LOST = "lock-lost";

  private final FakeCatalogStore catalogStore = new FakeCatalogStore();
  private final FakeIdGenerator ids = new FakeIdGenerator();
  private final FakeCatalogSyncStore syncs = new FakeCatalogSyncStore();
  private final FakeClock clock = new FakeClock(START);
  private final FakeCatalogCache cache = new FakeCatalogCache(clock);
  private final CompetitionCatalog catalog =
      new CompetitionCatalog(catalogStore, syncs, ids, clock, new CatalogChangedHandler(cache));
  private final FakeDataProvider dataProvider = new FakeDataProvider();
  private final FakeCatalogLock lock = new FakeCatalogLock(clock);

  private CatalogSyncRunner runner(String... competitions) {
    return new CatalogSyncRunner(
        catalog,
        dataProvider,
        syncs,
        lock,
        clock,
        ids,
        List.of(competitions),
        new DailySchedule(LocalTime.of(4, 17)));
  }

  @Test
  void syncBringsTheCompetitionOfTheDataProviderIntoTheCatalog() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    CatalogSyncRunner runner = runner(PL);

    runner.run(runner.start(SyncTrigger.MANUAL, Optional.empty()));

    assertThat(catalog.competitions(FIRST_PAGE).items())
        .containsExactly(new Competition(SECOND_ID, PREMIER_LEAGUE_NAME, ENGLAND));
  }

  @Test
  void recordsTheSyncWithItsTriggerStartEndAndTheOutcomeOfEachCompetition() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    CatalogSyncRunner runner = runner(PL);
    CatalogSync started = runner.start(SyncTrigger.MANUAL, Optional.empty());
    clock.advance(Duration.ofSeconds(3));

    runner.run(started);

    assertThat(syncs.sync(SYNC_ID))
        .contains(
            new CatalogSync(
                SYNC_ID, SyncTrigger.MANUAL, START, START.plusSeconds(3), List.of(PL), SYNCED_PL));
  }

  @Test
  void recordsTheStartBeforeRunningAndNoEndYet() {
    CatalogSync started = runner(PL).start(SyncTrigger.SCHEDULED, Optional.empty());

    assertThat(syncs.sync(started.id()))
        .contains(
            new CatalogSync(SYNC_ID, SyncTrigger.SCHEDULED, START, null, List.of(PL), List.of()));
  }

  @Test
  void competitionThatFailsDoesNotStopTheOthers() {
    dataProvider.makeFail(BL1, MISSING_CREDENTIALS);
    dataProvider.provide(PL, PREMIER_LEAGUE);
    CatalogSyncRunner runner = runner(BL1, PL);

    CatalogSync finished = runner.run(runner.start(SyncTrigger.MANUAL, Optional.empty()));

    assertThat(List.of(finished.outcomes(), catalog.competitions(FIRST_PAGE).items()))
        .containsExactly(
            List.of(
                new CompetitionOutcome(
                    BL1, CompetitionOutcome.Status.FAILED, MISSING_CREDENTIALS, null),
                new CompetitionOutcome(PL, CompetitionOutcome.Status.SYNCED, null, SECOND_ID)),
            List.of(new Competition(SECOND_ID, PREMIER_LEAGUE_NAME, ENGLAND)));
  }

  @Test
  void competitionTheCatalogRejectsFailsWithoutStoppingTheOthers() {
    dataProvider.provide(
        PL,
        new ProvidedCompetition(
            new ExternalReference(FOOTBALL_DATA, "2021"), " ", ENGLAND, List.of(), List.of()));
    dataProvider.provide(BL1, BUNDESLIGA);
    CatalogSyncRunner runner = runner(PL, BL1);

    CatalogSync finished = runner.run(runner.start(SyncTrigger.MANUAL, Optional.empty()));

    assertThat(finished.outcomes())
        .containsExactly(
            new CompetitionOutcome(
                PL, CompetitionOutcome.Status.FAILED, "rejected-by-catalog", null),
            new CompetitionOutcome(BL1, CompetitionOutcome.Status.SYNCED, null, THIRD_ID));
  }

  @Test
  void competitionWithMatchTheCatalogRejectsFailsAndKeepsNothingOfIt() {
    ExternalReference season = new ExternalReference(FOOTBALL_DATA, "2403");
    ProvidedMatch ofUnknownSeason =
        new ProvidedMatch(
            new ExternalReference(FOOTBALL_DATA, "537785"),
            new ExternalReference(FOOTBALL_DATA, "9999"),
            new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "57"), "Arsenal FC"),
            new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "61"), "Chelsea FC"),
            START,
            MatchStatus.SCHEDULED,
            null);
    dataProvider.provide(
        PL,
        new ProvidedCompetition(
            PREMIER_LEAGUE.reference(),
            PREMIER_LEAGUE_NAME,
            ENGLAND,
            List.of(
                new ProvidedSeason(
                    season, LocalDate.parse("2025-08-15"), LocalDate.parse("2026-05-24"))),
            List.of(ofUnknownSeason)));
    CatalogSyncRunner runner = runner(PL);

    CatalogSync finished = runner.run(runner.start(SyncTrigger.MANUAL, Optional.empty()));

    assertThat(List.of(finished.outcomes(), catalog.competitions(FIRST_PAGE).items()))
        .containsExactly(
            List.of(
                new CompetitionOutcome(
                    PL, CompetitionOutcome.Status.FAILED, "rejected-by-catalog", null)),
            List.of());
  }

  @Test
  void endOfTheSyncEvictsTheCachedReadsOfEverySeasonOfEachSyncedCompetition() {
    dataProvider.provide(
        PL,
        new ProvidedCompetition(
            PREMIER_LEAGUE.reference(),
            PREMIER_LEAGUE_NAME,
            ENGLAND,
            List.of(
                new ProvidedSeason(
                    new ExternalReference(FOOTBALL_DATA, "2287"),
                    LocalDate.parse("2024-08-16"),
                    LocalDate.parse("2025-05-25"))),
            List.of()));
    CatalogSyncRunner runner = runner(PL);
    runner.run(runner.start(SyncTrigger.MANUAL, Optional.empty()));
    CatalogCache.Owner noLongerSent = CatalogCache.Owner.of(CatalogChanged.Entity.SEASON, THIRD_ID);
    cache.fill((CatalogCache.Miss) cache.lookup(noLongerSent, "/seasons/" + THIRD_ID), "{}");
    dataProvider.provide(PL, PREMIER_LEAGUE);

    runner.run(runner.start(SyncTrigger.MANUAL, Optional.empty()));

    assertThat(cache.lookup(noLongerSent, "/seasons/" + THIRD_ID))
        .isInstanceOf(CatalogCache.Miss.class);
  }

  @Test
  void syncingTwiceGivesTheSameCatalog() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    dataProvider.provide(BL1, BUNDESLIGA);
    CatalogSyncRunner runner = runner(PL, BL1);
    runner.run(runner.start(SyncTrigger.MANUAL, Optional.empty()));
    Page<Competition> once = catalog.competitions(FIRST_PAGE);

    runner.run(runner.start(SyncTrigger.MANUAL, Optional.empty()));

    assertThat(catalog.competitions(FIRST_PAGE)).isEqualTo(once);
  }

  @Test
  void syncUpdatesWhatChangedInTheDataProvider() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    CatalogSyncRunner runner = runner(PL);
    runner.run(runner.start(SyncTrigger.MANUAL, Optional.empty()));
    dataProvider.provide(
        PL,
        new ProvidedCompetition(
            PREMIER_LEAGUE.reference(),
            "English Premier League",
            "United Kingdom",
            List.of(),
            List.of()));

    runner.run(runner.start(SyncTrigger.MANUAL, Optional.empty()));

    assertThat(catalog.competitions(FIRST_PAGE).items())
        .containsExactly(new Competition(SECOND_ID, "English Premier League", "United Kingdom"));
  }

  @Test
  void competitionTheDataProviderNoLongerSendsStaysInTheCatalog() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    CatalogSyncRunner runner = runner(PL);
    runner.run(runner.start(SyncTrigger.MANUAL, Optional.empty()));
    dataProvider.forget(PL);

    CatalogSync second = runner.run(runner.start(SyncTrigger.MANUAL, Optional.empty()));

    assertThat(List.of(second.outcomes(), catalog.competitions(FIRST_PAGE).items()))
        .containsExactly(
            List.of(
                new CompetitionOutcome(
                    PL, CompetitionOutcome.Status.FAILED, FakeDataProvider.UNKNOWN, null)),
            List.of(new Competition(SECOND_ID, PREMIER_LEAGUE_NAME, ENGLAND)));
  }

  @Test
  void syncOfOneCompetitionCoversOnlyThatCompetition() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    dataProvider.provide(BL1, BUNDESLIGA);
    CatalogSyncRunner runner = runner(PL, BL1);

    CatalogSync finished = runner.run(runner.start(SyncTrigger.MANUAL, Optional.of(BL1)));

    assertThat(List.of(finished.competitions(), catalog.competitions(FIRST_PAGE).items()))
        .containsExactly(
            List.of(BL1), List.of(new Competition(SECOND_ID, "Bundesliga", "Germany")));
  }

  @Test
  void competitionOutsideTheConfigurationIsUnknownAndStartsNoSync() {
    CatalogSyncRunner runner = runner(PL);

    UnknownCompetitionError error =
        catchThrowableOfType(
            UnknownCompetitionError.class,
            () -> runner.start(SyncTrigger.MANUAL, Optional.of(BL1)));

    assertThat(List.of(error.code(), syncs.latest()))
        .containsExactly(new ProblemCode("catalog.unknown-competition"), Optional.empty());
  }

  @Test
  void circuitThatOpensStopsTheSyncAndMarksTheRemainingCompetitionsCircuitOpen() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    dataProvider.provide(SA, BUNDESLIGA);
    dataProvider.tripCircuitOn(BL1);
    CatalogSyncRunner runner = runner(PL, BL1, SA);

    CatalogSync finished = runner.run(runner.start(SyncTrigger.SCHEDULED, Optional.empty()));

    assertThat(finished.outcomes())
        .extracting(CompetitionOutcome::competition, CompetitionOutcome::status)
        .containsExactly(
            tuple(PL, CompetitionOutcome.Status.SYNCED),
            tuple(BL1, CompetitionOutcome.Status.FAILED),
            tuple(SA, CompetitionOutcome.Status.CIRCUIT_OPEN));
  }

  @Test
  void circuitThatOpensKeepsTheRemainingCompetitionsOutOfTheCatalog() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    dataProvider.provide(BL1, BUNDESLIGA);
    dataProvider.tripCircuitOn(PL);
    CatalogSyncRunner runner = runner(PL, BL1);

    runner.run(runner.start(SyncTrigger.SCHEDULED, Optional.empty()));

    assertThat(catalog.competitions(FIRST_PAGE).items()).isEmpty();
  }

  @Test
  void scheduledSyncWithTheCircuitOpenRecordsEveryCompetitionCircuitOpen() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    dataProvider.openCircuit();
    CatalogSyncRunner runner = runner(PL);

    CatalogSync finished = runner.run(runner.start(SyncTrigger.SCHEDULED, Optional.empty()));

    assertThat(finished.outcomes()).containsExactly(CompetitionOutcome.circuitOpen(PL));
  }

  @Test
  void manualSyncWithTheCircuitOpenIsDependencyUnavailableAndStartsNoSync() {
    dataProvider.openCircuit();
    CatalogSyncRunner runner = runner(PL);

    DataProviderUnavailableError error =
        catchThrowableOfType(
            DataProviderUnavailableError.class,
            () -> runner.start(SyncTrigger.MANUAL, Optional.empty()));

    assertThat(List.of(error.code(), syncs.latest()))
        .containsExactly(new ProblemCode("common.dependency-unavailable"), Optional.empty());
  }

  @Test
  void manualSyncStartsAgainOnceTheCircuitCloses() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    dataProvider.openCircuit();
    CatalogSyncRunner runner = runner(PL);
    var _ = catchThrowable(() -> runner.start(SyncTrigger.MANUAL, Optional.empty()));
    dataProvider.closeCircuit();

    CatalogSync finished = runner.run(runner.start(SyncTrigger.MANUAL, Optional.empty()));

    assertThat(finished.outcomes()).isEqualTo(SYNCED_PL);
  }

  @Test
  void findsTheSyncById() {
    CatalogSyncRunner runner = runner(PL);
    CatalogSync started = runner.start(SyncTrigger.MANUAL, Optional.empty());

    assertThat(runner.sync(SYNC_ID)).isEqualTo(started);
  }

  @Test
  void unknownSyncIdIsSyncNotFound() {
    CatalogSyncRunner runner = runner(PL);

    CatalogSyncNotFoundError error =
        catchThrowableOfType(CatalogSyncNotFoundError.class, () -> runner.sync(SECOND_ID));

    assertThat(error.code()).isEqualTo(new ProblemCode("catalog.sync-not-found"));
  }

  @Test
  void latestIsTheSyncThatStartedLast() {
    CatalogSyncRunner runner = runner(PL);
    runner.start(SyncTrigger.SCHEDULED, Optional.empty());
    clock.advance(Duration.ofMinutes(1));
    CatalogSync later = runner.start(SyncTrigger.MANUAL, Optional.empty());

    assertThat(runner.latest()).isEqualTo(later);
  }

  @Test
  void latestBeforeAnySyncIsSyncNotFound() {
    CatalogSyncRunner runner = runner(PL);

    CatalogSyncNotFoundError error =
        catchThrowableOfType(CatalogSyncNotFoundError.class, runner::latest);

    assertThat(error.code()).isEqualTo(new ProblemCode("catalog.sync-not-found"));
  }

  @Test
  void scheduledSyncRunsOnceEachDayWhenTheClockReachesTheDailyTime() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    CatalogSyncRunner runner = runner(PL);
    clock.advance(Duration.ofHours(4).plusMinutes(16).plusSeconds(59));
    final Optional<CatalogSync> beforeTheTime = runner.runScheduledIfDue();
    clock.advance(Duration.ofSeconds(1));
    final Optional<CatalogSync> atTheTime = runner.runScheduledIfDue();
    clock.advance(Duration.ofHours(1));
    final Optional<CatalogSync> laterThatDay = runner.runScheduledIfDue();
    clock.advance(Duration.ofDays(1));
    Optional<CatalogSync> theNextDay = runner.runScheduledIfDue();

    assertThat(
            Stream.of(beforeTheTime, atTheTime, laterThatDay, theNextDay)
                .map(sync -> sync.map(s -> List.of(s.trigger(), s.startedAt(), s.outcomes())))
                .toList())
        .containsExactly(
            Optional.empty(),
            Optional.of(
                List.of(SyncTrigger.SCHEDULED, Instant.parse("2026-01-01T04:17:00Z"), SYNCED_PL)),
            Optional.empty(),
            Optional.of(
                List.of(SyncTrigger.SCHEDULED, Instant.parse("2026-01-02T05:17:00Z"), SYNCED_PL)));
  }

  @Test
  void scheduledSyncDoesNotRunForDailyTimeThatPassedBeforeTheRunnerWasCreated() {
    clock.advance(Duration.ofHours(5));
    CatalogSyncRunner runner = runner(PL);

    assertThat(runner.runScheduledIfDue()).isEmpty();
  }

  @Test
  void syncThatBreaksUnexpectedlyKeepsTheOutcomesAlreadyDoneAndRecordsItsEnd() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    dataProvider.breakDown(BL1);
    CatalogSyncRunner runner = runner(PL, BL1);
    CatalogSync started = runner.start(SyncTrigger.MANUAL, Optional.empty());

    var _ = catchThrowable(() -> runner.run(started));

    assertThat(syncs.sync(SYNC_ID))
        .contains(
            new CatalogSync(
                SYNC_ID, SyncTrigger.MANUAL, START, START, List.of(PL, BL1), SYNCED_PL));
  }

  @Test
  void syncHoldsTheLockUntilItEnds() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    CatalogSyncRunner runner = runner(PL);
    CatalogSync started = runner.start(SyncTrigger.MANUAL, Optional.empty());
    final boolean otherWhileRunning = lock.acquire(OTHER_REPLICA);

    runner.run(started);

    assertThat(List.of(otherWhileRunning, lock.acquire(OTHER_REPLICA)))
        .containsExactly(false, true);
  }

  @Test
  void manualSyncWhileAnotherHoldsTheLockIsSyncInProgressAndRecordsNothing() {
    lock.acquire(OTHER_REPLICA);
    CatalogSyncRunner runner = runner(PL);

    CatalogSyncInProgressError error =
        catchThrowableOfType(
            CatalogSyncInProgressError.class,
            () -> runner.start(SyncTrigger.MANUAL, Optional.empty()));

    assertThat(List.of(error.code(), syncs.latest()))
        .containsExactly(new ProblemCode("catalog.sync-in-progress"), Optional.empty());
  }

  @Test
  void scheduledSyncWhileAnotherHoldsTheLockSkipsItsTurnAndRecordsNothing() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    CatalogSyncRunner runner = runner(PL);
    clock.advance(Duration.ofHours(4).plusMinutes(17));
    lock.acquire(OTHER_REPLICA);
    final Optional<CatalogSync> whileHeld = runner.runScheduledIfDue();
    final Optional<CatalogSync> recorded = syncs.latest();
    lock.release(OTHER_REPLICA);
    clock.advance(Duration.ofMinutes(1));

    Optional<CatalogSync> laterThatDay = runner.runScheduledIfDue();

    assertThat(List.of(whileHeld, recorded, laterThatDay))
        .containsExactly(Optional.empty(), Optional.empty(), Optional.empty());
  }

  @Test
  void syncRenewsItsLockOnceOneThirdOfTheTtlPassed() {
    CatalogSyncRunner runner = runner(PL);
    runner.start(SyncTrigger.MANUAL, Optional.empty());
    clock.advance(Duration.ofSeconds(19));
    runner.renewLocksIfDue();
    clock.advance(Duration.ofSeconds(1));
    runner.renewLocksIfDue();
    clock.advance(Duration.ofSeconds(59));

    assertThat(lock.acquire(OTHER_REPLICA)).isFalse();
  }

  @Test
  void syncDoesNotRenewItsLockBeforeOneThirdOfTheTtlPassed() {
    CatalogSyncRunner runner = runner(PL);
    runner.start(SyncTrigger.MANUAL, Optional.empty());
    clock.advance(Duration.ofSeconds(19));
    runner.renewLocksIfDue();
    clock.advance(Duration.ofSeconds(41));

    assertThat(lock.acquire(OTHER_REPLICA)).isTrue();
  }

  @Test
  void syncThatLostItsLockStopsBeforeTheNextCallToTheDataProvider() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    dataProvider.provide(BL1, BUNDESLIGA);
    CatalogSyncRunner runner = runner(PL, BL1);
    final CatalogSync started = runner.start(SyncTrigger.MANUAL, Optional.empty());
    clock.advance(Duration.ofSeconds(60));
    lock.acquire(OTHER_REPLICA);
    runner.renewLocksIfDue();

    CatalogSync finished = runner.run(started);

    assertThat(List.of(finished.outcomes(), catalog.competitions(FIRST_PAGE).items()))
        .containsExactly(
            List.of(
                CompetitionOutcome.failed(PL, LOCK_LOST),
                CompetitionOutcome.failed(BL1, LOCK_LOST)),
            List.of());
  }

  @Test
  void syncThatLostItsLockLeavesTheLockOfTheNewOwner() {
    CatalogSyncRunner runner = runner(PL);
    final CatalogSync started = runner.start(SyncTrigger.MANUAL, Optional.empty());
    clock.advance(Duration.ofSeconds(60));
    lock.acquire(OTHER_REPLICA);
    runner.renewLocksIfDue();

    runner.run(started);

    assertThat(lock.acquire(THIRD_REPLICA)).isFalse();
  }

  @Test
  void syncWhoseLockCannotBeRenewedCountsItAsLost() {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    CatalogSyncRunner runner = runner(PL);
    final CatalogSync started = runner.start(SyncTrigger.MANUAL, Optional.empty());
    clock.advance(Duration.ofSeconds(20));
    lock.breakDown();
    Throwable renewal = catchThrowable(runner::renewLocksIfDue);
    lock.clear();

    CatalogSync finished = runner.run(started);

    assertThat(List.of(renewal.getClass(), finished.outcomes()))
        .containsExactly(
            CatalogLockFailure.class, List.of(CompetitionOutcome.failed(PL, LOCK_LOST)));
  }
}
