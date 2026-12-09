// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.Clock;
import java.time.Duration;
import java.time.Instant;

/** {@link Clock} that stands still at its start until the test advances it. */
public final class FakeClock implements Clock {

  private static final Instant DEFAULT_START = Instant.parse("2026-01-01T00:00:00Z");

  private Instant current;

  /** Creates a clock that tells {@code 2026-01-01T00:00:00Z} until advanced. */
  public FakeClock() {
    this(DEFAULT_START);
  }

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
