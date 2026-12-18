// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.CatalogSync;
import ai.renai.scout.catalog.domain.CatalogSyncStore;
import ai.renai.scout.catalog.domain.CompetitionOutcome;
import ai.renai.scout.catalog.domain.SyncTrigger;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link CatalogSyncStore} keeps. A concrete subclass runs it against one
 * implementation by returning a new, empty store from {@link #newCatalogSyncStore()}.
 */
public abstract class CatalogSyncStoreContract {

  private static final UUID FIRST_ID = UUID.fromString("01900000-0000-7000-8000-000000000001");
  private static final UUID SECOND_ID = UUID.fromString("01900000-0000-7000-8000-000000000002");
  private static final UUID THIRD_ID = UUID.fromString("01900000-0000-7000-8000-0000000000a3");
  private static final String BL1 = "BL1";
  private static final UUID PREMIER_LEAGUE =
      UUID.fromString("01900000-0000-7000-8000-0000000000c1");
  private static final UUID BUNDESLIGA = UUID.fromString("01900000-0000-7000-8000-0000000000c2");
  private static final Instant START = Instant.parse("2026-01-01T04:17:00.123456Z");
  private static final CatalogSync STARTED =
      new CatalogSync(FIRST_ID, SyncTrigger.SCHEDULED, START, null, List.of("PL", BL1), List.of());
  private static final CatalogSync FINISHED =
      new CatalogSync(
          FIRST_ID,
          SyncTrigger.SCHEDULED,
          START,
          START.plusSeconds(90),
          List.of("PL", BL1),
          List.of(
              new CompetitionOutcome("PL", CompetitionOutcome.Status.SYNCED, null, PREMIER_LEAGUE),
              new CompetitionOutcome(
                  BL1, CompetitionOutcome.Status.FAILED, "missing-credentials", null)));

  /** Returns a store that no test has saved into yet. */
  protected abstract CatalogSyncStore newCatalogSyncStore();

  @Test
  void newStoreHasNoLatestSync() {
    assertThat(newCatalogSyncStore().latest()).isEmpty();
  }

  @Test
  void findsTheStartedSyncById() {
    CatalogSyncStore store = newCatalogSyncStore();

    store.save(STARTED);

    assertThat(store.sync(FIRST_ID)).contains(STARTED);
  }

  @Test
  void findsNoSyncForAnUnknownId() {
    CatalogSyncStore store = newCatalogSyncStore();
    store.save(STARTED);

    assertThat(store.sync(SECOND_ID)).isEmpty();
  }

  @Test
  void savingTheSameSyncAgainReplacesItsEndAndOutcomes() {
    CatalogSyncStore store = newCatalogSyncStore();
    store.save(STARTED);

    store.save(FINISHED);

    assertThat(List.of(store.sync(FIRST_ID), store.latest())).containsOnly(Optional.of(FINISHED));
  }

  @Test
  void latestIsTheSyncThatStartedLast() {
    CatalogSyncStore store = newCatalogSyncStore();
    CatalogSync later =
        new CatalogSync(
            SECOND_ID, SyncTrigger.MANUAL, START.plusSeconds(60), null, List.of("PL"), List.of());
    store.save(later);
    store.save(STARTED);

    assertThat(store.latest()).contains(later);
  }

  @Test
  void latestAmongSyncsThatStartedAtTheSameInstantIsTheOneWithTheGreatestId() {
    CatalogSyncStore store = newCatalogSyncStore();
    CatalogSync greatestId =
        new CatalogSync(THIRD_ID, SyncTrigger.MANUAL, START, null, List.of("PL"), List.of());
    CatalogSync smallerId =
        new CatalogSync(SECOND_ID, SyncTrigger.MANUAL, START, null, List.of("PL"), List.of());
    store.save(greatestId);
    store.save(smallerId);

    assertThat(store.latest()).contains(greatestId);
  }

  @Test
  void findsSyncThatSyncedCompetitionWithoutRecordingItsId() {
    CatalogSyncStore store = newCatalogSyncStore();
    CatalogSync withoutId =
        new CatalogSync(
            SECOND_ID,
            SyncTrigger.MANUAL,
            START,
            START.plusSeconds(1),
            List.of("PL"),
            List.of(new CompetitionOutcome("PL", CompetitionOutcome.Status.SYNCED, null, null)));

    store.save(withoutId);

    assertThat(store.sync(SECOND_ID)).contains(withoutId);
  }

  @Test
  void keepsTheCompetitionsTheOpenCircuitKeptOutOfTheSync() {
    CatalogSyncStore store = newCatalogSyncStore();
    CatalogSync circuitOpen =
        new CatalogSync(
            SECOND_ID,
            SyncTrigger.SCHEDULED,
            START,
            START.plusSeconds(5),
            List.of(BL1),
            List.of(CompetitionOutcome.circuitOpen(BL1)));

    store.save(circuitOpen);

    assertThat(store.sync(SECOND_ID)).contains(circuitOpen);
  }

  @Test
  void lastSyncedIsTheLatestEndOfTheFinishedSyncsThatSyncedTheCompetition() {
    CatalogSyncStore store = newCatalogSyncStore();
    store.save(FINISHED);
    store.save(synced(SECOND_ID, START.plusSeconds(3_600), PREMIER_LEAGUE));
    store.save(synced(THIRD_ID, START.plusSeconds(600), PREMIER_LEAGUE));

    assertThat(store.lastSynced(PREMIER_LEAGUE)).contains(START.plusSeconds(3_600 + 30));
  }

  @Test
  void lastSyncedIgnoresSyncsThatFailedTheCompetitionOrHaveNotFinished() {
    CatalogSyncStore store = newCatalogSyncStore();
    store.save(FINISHED);
    store.save(
        new CatalogSync(
            SECOND_ID,
            SyncTrigger.MANUAL,
            START.plusSeconds(3_600),
            null,
            List.of(BL1),
            List.of(
                new CompetitionOutcome(BL1, CompetitionOutcome.Status.SYNCED, null, BUNDESLIGA))));

    assertThat(List.of(store.lastSynced(BUNDESLIGA), store.lastSynced(PREMIER_LEAGUE)))
        .containsExactly(Optional.empty(), Optional.of(START.plusSeconds(90)));
  }

  @Test
  void syncedCompetitionIsTheOneTheSyncThatStartedLastBroughtUnderTheCode() {
    CatalogSyncStore store = newCatalogSyncStore();
    UUID renewed = UUID.fromString("01900000-0000-7000-8000-0000000000c3");
    store.save(synced(SECOND_ID, START.plusSeconds(3_600), renewed));
    store.save(FINISHED);

    assertThat(store.syncedCompetition("PL")).contains(renewed);
  }

  @Test
  void syncedCompetitionCountsStartedSyncAndIgnoresCompetitionsThatFailed() {
    CatalogSyncStore store = newCatalogSyncStore();
    store.save(FINISHED);
    store.save(
        new CatalogSync(
            SECOND_ID,
            SyncTrigger.MANUAL,
            START.plusSeconds(3_600),
            null,
            List.of("PL"),
            List.of(
                new CompetitionOutcome("PL", CompetitionOutcome.Status.SYNCED, null, BUNDESLIGA))));

    assertThat(List.of(store.syncedCompetition("PL"), store.syncedCompetition(BL1)))
        .containsExactly(Optional.of(BUNDESLIGA), Optional.empty());
  }

  private static CatalogSync synced(UUID id, Instant startedAt, UUID competition) {
    return new CatalogSync(
        id,
        SyncTrigger.SCHEDULED,
        startedAt,
        startedAt.plusSeconds(30),
        List.of("PL"),
        List.of(new CompetitionOutcome("PL", CompetitionOutcome.Status.SYNCED, null, competition)));
  }
}
