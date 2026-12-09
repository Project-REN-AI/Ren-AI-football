// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.domain.CatalogSync;
import ai.renai.scout.catalog.domain.CatalogSyncRunner;
import ai.renai.scout.catalog.domain.CompetitionCatalog;
import ai.renai.scout.catalog.domain.DailySchedule;
import ai.renai.scout.catalog.domain.SyncTrigger;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeDataProvider;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DailySyncTickerTest {

  private final FakeCatalogSyncStore syncs = new FakeCatalogSyncStore();
  private final FakeClock clock = new FakeClock(Instant.parse("2026-01-01T00:00:00Z"));
  private final FakeIdGenerator ids = new FakeIdGenerator();

  @Test
  void runsTheScheduledSyncAfterBeingStoppedAndStartedAgain() throws Exception {
    CatalogSyncRunner runner =
        new CatalogSyncRunner(
            new CompetitionCatalog(new FakeCatalogStore(), syncs, ids, clock),
            new FakeDataProvider(),
            syncs,
            clock,
            ids,
            List.of("PL"),
            new DailySchedule(LocalTime.of(4, 17)));
    try (DailySyncTicker ticker = new DailySyncTicker(runner, Duration.ofMillis(20))) {
      ticker.start();
      ticker.stop();
      ticker.start();

      clock.advance(Duration.ofHours(5));

      Optional<CatalogSync> scheduled =
          await().atMost(Duration.ofSeconds(5)).until(syncs::latest, Optional::isPresent);

      ticker.stop();
      assertThat(scheduled.map(CatalogSync::trigger)).contains(SyncTrigger.SCHEDULED);
    }
  }
}
