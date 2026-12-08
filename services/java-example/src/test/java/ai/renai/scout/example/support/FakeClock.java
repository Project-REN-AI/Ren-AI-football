// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.support;

import ai.renai.scout.example.domain.Clock;
import java.time.Duration;
import java.time.Instant;

/** {@link Clock} that stands still at its start until the test advances it. */
public final class FakeClock implements Clock {

  private Instant current;

  /** Creates a clock that tells {@code start} until advanced. */
  public FakeClock(Instant start) {
    this.current = start;
  }

  @Override
  public synchronized Instant now() {
    return current;
  }

  /**
   * Moves the clock forward by {@code duration}.
   *
   * @throws IllegalArgumentException if {@code duration} is negative
   */
  public synchronized void advance(Duration duration) {
    if (duration.isNegative()) {
      throw new IllegalArgumentException("the clock cannot run backwards by " + duration);
    }
    current = current.plus(duration);
  }
}
