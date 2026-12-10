// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ai.renai.scout.catalog.domain.CatalogChangedHandler;
import ai.renai.scout.catalog.domain.CatalogSync;
import ai.renai.scout.catalog.domain.CatalogSyncRunner;
import ai.renai.scout.catalog.domain.CompetitionCatalog;
import ai.renai.scout.catalog.domain.DailySchedule;
import ai.renai.scout.catalog.domain.SyncTrigger;
import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeCatalogLock;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeDataProvider;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.Test;

class CatalogSyncLauncherTest {

  private final FakeCatalogSyncStore syncs = new FakeCatalogSyncStore();
  private final FakeClock clock = new FakeClock();
  private final FakeIdGenerator ids = new FakeIdGenerator();
  private final FakeCatalogLock lock = new FakeCatalogLock(clock);
  private final CatalogSyncRunner runner =
      new CatalogSyncRunner(
          new CompetitionCatalog(
              new FakeCatalogStore(),
              syncs,
              ids,
              clock,
              new CatalogChangedHandler(new FakeCatalogCache(clock))),
          new FakeDataProvider(),
          syncs,
          lock,
          clock,
          ids,
          List.of("PL"),
          new DailySchedule(LocalTime.of(4, 17)));

  @Test
  void syncLaunchedAfterTheServiceStoppedEndsAndReleasesTheLock() {
    CatalogSyncLauncher launcher = new CatalogSyncLauncher(runner);
    launcher.destroy();
    CatalogSync started = runner.start(SyncTrigger.MANUAL, Optional.empty());

    Throwable rejected = catchThrowable(() -> launcher.launch(started));

    assertThat(
            List.of(
                rejected.getClass(),
                syncs.sync(started.id()).map(CatalogSync::finishedAt).isPresent(),
                lock.held()))
        .containsExactly(RejectedExecutionException.class, true, false);
  }
}
