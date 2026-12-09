// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.sync;

import ai.renai.scout.catalog.domain.CatalogSync;
import ai.renai.scout.catalog.domain.CatalogSyncRunner;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;

/**
 * Runs each started {@link CatalogSync} on a virtual thread of its own, so whoever started it does
 * not wait for it, and logs a sync that fails as a whole. Stops the syncs still running when the
 * service stops.
 */
public final class CatalogSyncLauncher implements DisposableBean {

  private static final Logger LOGGER = LoggerFactory.getLogger(CatalogSyncLauncher.class);

  private final CatalogSyncRunner runner;
  private final ExecutorService threads =
      Executors.newThreadPerTaskExecutor(
          Thread.ofVirtual()
              .name("catalog-sync-", 1)
              .uncaughtExceptionHandler((thread, failure) ->
                  LOGGER.atError().setCause(failure).log("catalog sync failed"))
              .factory());

  /** Creates the launcher that runs each sync with {@code runner}. */
  public CatalogSyncLauncher(CatalogSyncRunner runner) {
    this.runner = runner;
  }

  /** Runs {@code started} in the background and returns at once. */
  public void launch(CatalogSync started) {
    threads.execute(() -> runner.run(started));
  }

  @Override
  public void destroy() {
    threads.shutdownNow();
  }
}
