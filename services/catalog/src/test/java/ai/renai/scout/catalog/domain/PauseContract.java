// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Contract every {@link Pause} keeps on the {@link Clock} whose time it lets pass, run against each
 * implementation by a subclass.
 */
public abstract class PauseContract {

  private static final Duration SHORT = Duration.ofMillis(20);

  /** Returns a new instance of the implementation under test. */
  protected abstract Pause newPause();

  /** Returns the clock on which the pauses of {@link #newPause()} pass. */
  protected abstract Clock clockOfPause();

  @Test
  void afterThePauseTheClockReadsAtLeastItsDurationLater() throws InterruptedException {
    Pause pause = newPause();
    Instant before = clockOfPause().now();

    pause.pause(SHORT);

    assertThat(clockOfPause().now()).isAfterOrEqualTo(before.plus(SHORT));
  }

  @Test
  void interruptedThreadDoesNotWaitAndHasItsFlagCleared() {
    Pause pause = newPause();
    Thread.currentThread().interrupt();

    Throwable thrown = catchThrowable(() -> pause.pause(Duration.ofHours(1)));

    assertThat(List.of(thrown instanceof InterruptedException, Thread.interrupted()))
        .containsExactly(true, false);
  }
}
