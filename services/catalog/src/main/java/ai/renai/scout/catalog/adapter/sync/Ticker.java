// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.sync;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ScheduledFuture;
import org.jspecify.annotations.Nullable;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.concurrent.SimpleAsyncTaskScheduler;

/**
 * Runs a task every {@code interval} while the service runs, on a virtual thread named after the
 * ticker, each run starting {@code interval} after the previous one ends. A run that fails is
 * logged and the next one runs all the same. Stopping pauses the runs until it starts again;
 * closing ends them for good.
 */
public final class Ticker implements SmartLifecycle, AutoCloseable {

  private final Runnable task;
  private final Duration interval;
  private final SimpleAsyncTaskScheduler scheduler = new SimpleAsyncTaskScheduler();
  private @Nullable ScheduledFuture<?> runs;
  private boolean running;

  /** Creates the ticker {@code name} that runs {@code task} every {@code interval}. */
  public Ticker(String name, Runnable task, Duration interval) {
    this.task = task;
    this.interval = interval;
    scheduler.setVirtualThreads(true);
    scheduler.setThreadNamePrefix(name + "-");
  }

  @Override
  public synchronized void start() {
    if (!running) {
      runs =
          scheduler.scheduleWithFixedDelay(
              task, scheduler.getClock().instant().plus(interval), interval);
      running = true;
    }
  }

  @Override
  public synchronized void stop() {
    if (running) {
      Objects.requireNonNull(runs).cancel(false);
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
