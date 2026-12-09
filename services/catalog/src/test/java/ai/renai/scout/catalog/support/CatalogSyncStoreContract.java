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

  private static final String PL = "PL";
  private static final String BL1 = "BL1";
  private static final UUID FIRST_ID = UUID.fromString("01900000-0000-7000-8000-000000000001");
  private static final UUID SECOND_ID = UUID.fromString("01900000-0000-7000-8000-000000000002");
  private static final UUID THIRD_ID = UUID.fromString("01900000-0000-7000-8000-0000000000a3");
  private static final Instant START = Instant.parse("2026-01-01T04:17:00.123456Z");
  private static final CatalogSync STARTED =
      new CatalogSync(FIRST_ID, SyncTrigger.SCHEDULED, START, null, List.of(PL, BL1), List.of());
  private static final CatalogSync FINISHED =
      new CatalogSync(
          FIRST_ID,
          SyncTrigger.SCHEDULED,
          START,
          START.plusSeconds(90),
          List.of(PL, BL1),
          List.of(
              new CompetitionOutcome(PL, CompetitionOutcome.Status.SYNCED, null),
              new CompetitionOutcome(
                  BL1, CompetitionOutcome.Status.FAILED, "missing-credentials")));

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
            SECOND_ID, SyncTrigger.MANUAL, START.plusSeconds(60), null, List.of(PL), List.of());
    store.save(later);
    store.save(STARTED);

    assertThat(store.latest()).contains(later);
  }

  @Test
  void latestAmongSyncsThatStartedAtTheSameInstantIsTheOneWithTheGreatestId() {
    CatalogSyncStore store = newCatalogSyncStore();
    CatalogSync greatestId =
        new CatalogSync(THIRD_ID, SyncTrigger.MANUAL, START, null, List.of(PL), List.of());
    CatalogSync smallerId =
        new CatalogSync(SECOND_ID, SyncTrigger.MANUAL, START, null, List.of(PL), List.of());
    store.save(greatestId);
    store.save(smallerId);

    assertThat(store.latest()).contains(greatestId);
  }

  @Test
  void keepsTheCompetitionsTheOpenCircuitKeptOutOfTheSync() {
    CatalogSyncStore store = newCatalogSyncStore();
    CatalogSync circuitOpen =
        new CatalogSync(
            FIRST_ID,
            SyncTrigger.SCHEDULED,
            START,
            START.plusSeconds(5),
            List.of(PL, BL1),
            List.of(
                new CompetitionOutcome(PL, CompetitionOutcome.Status.SYNCED, null),
                new CompetitionOutcome(BL1, CompetitionOutcome.Status.CIRCUIT_OPEN, null)));

    store.save(circuitOpen);

    assertThat(store.sync(FIRST_ID)).contains(circuitOpen);
  }
}
