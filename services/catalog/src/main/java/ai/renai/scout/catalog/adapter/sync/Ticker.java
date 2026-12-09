// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.sync;

import java.time.Duration;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.concurrent.SimpleAsyncTaskScheduler;

/**
 * Runs a task every {@code interval} while the service runs, on a virtual thread named after the
 * ticker, each run starting {@code interval} after the previous one ends; the task decides by the
 * {@code Clock} port whether it has anything to do. A run that fails is logged and the next one
 * runs all the same.
 */
public final class Ticker implements SmartLifecycle {

  private final Runnable task;
  private final Duration interval;
  private final SimpleAsyncTaskScheduler scheduler = new SimpleAsyncTaskScheduler();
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
    var _ =
        scheduler.scheduleWithFixedDelay(
            task, scheduler.getClock().instant().plus(interval), interval);
    running = true;
  }

  @Override
  public synchronized void stop() {
    scheduler.close();
    running = false;
  }

  @Override
  public synchronized boolean isRunning() {
    return running;
  }
}
