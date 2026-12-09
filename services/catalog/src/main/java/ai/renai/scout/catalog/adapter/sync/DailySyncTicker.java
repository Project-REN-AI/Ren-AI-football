// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.sync;

import ai.renai.scout.catalog.domain.CatalogSyncRunner;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ScheduledFuture;
import org.jspecify.annotations.Nullable;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.concurrent.SimpleAsyncTaskScheduler;

/**
 * Asks the {@link CatalogSyncRunner}, every {@code checkInterval} while the service runs, to run
 * the scheduled sync if its daily time has come; the runner decides by the {@code Clock} port. A
 * check that fails is logged and the next one runs all the same. Stopping pauses the checks until
 * it starts again; closing ends them for good.
 */
public final class DailySyncTicker implements SmartLifecycle, AutoCloseable {

  private final CatalogSyncRunner runner;
  private final Duration checkInterval;
  private final SimpleAsyncTaskScheduler scheduler = new SimpleAsyncTaskScheduler();
  private @Nullable ScheduledFuture<?> checks;
  private boolean running;

  /** Creates the ticker that checks {@code runner} every {@code checkInterval}. */
  public DailySyncTicker(CatalogSyncRunner runner, Duration checkInterval) {
    this.runner = runner;
    this.checkInterval = checkInterval;
    scheduler.setVirtualThreads(true);
    scheduler.setThreadNamePrefix("catalog-sync-tick-");
  }

  @Override
  public synchronized void start() {
    if (!running) {
      checks =
          scheduler.scheduleWithFixedDelay(
              runner::runScheduledIfDue,
              scheduler.getClock().instant().plus(checkInterval),
              checkInterval);
      running = true;
    }
  }

  @Override
  public synchronized void stop() {
    if (running) {
      Objects.requireNonNull(checks).cancel(false);
      running = false;
    }
  }

  @Override
  public synchronized boolean isRunning() {
    return running;
  }

  @Override
  public synchronized void close() {
    stop();
    scheduler.close();
  }
}
