// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Contract every {@link Clock} keeps, run against each implementation by a subclass. */
public abstract class ClockContract {

  /** Returns a new instance of the implementation under test. */
  protected abstract Clock newClock();

  @Test
  void timeDoesNotRunBackwardsAcrossReads() {
    Clock clock = newClock();

    Instant first = clock.now();
    Instant second = clock.now();

    assertThat(second).isAfterOrEqualTo(first);
  }
}
