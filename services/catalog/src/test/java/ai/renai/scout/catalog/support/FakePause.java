// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.Pause;
import java.time.Duration;

/**
 * {@link Pause} that returns at once, advancing its {@link FakeClock} by the duration, and that
 * throws {@link InterruptedException} on an interrupted thread, clearing its flag, as a sleep does.
 */
public final class FakePause implements Pause {

  private final FakeClock clock;

  /** Creates the pause that lets the time of {@code clock} pass. */
  public FakePause(FakeClock clock) {
    this.clock = clock;
  }

  @Override
  public void pause(Duration duration) throws InterruptedException {
    if (Thread.interrupted()) {
      throw new InterruptedException("interrupted before a pause of " + duration);
    }
    clock.advance(duration);
  }
}
