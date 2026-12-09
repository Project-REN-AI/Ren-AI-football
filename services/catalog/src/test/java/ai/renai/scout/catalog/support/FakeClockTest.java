// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class FakeClockTest {

  private static final Instant START = Instant.parse("2026-12-08T12:00:00Z");

  @Test
  void standsStillAtTheStartUntilAdvanced() {
    FakeClock clock = new FakeClock(START);

    assertThat(List.of(clock.now(), clock.now())).containsOnly(START);
  }

  @Test
  void movesForwardByTheAdvancedDuration() {
    FakeClock clock = new FakeClock(START);

    clock.advance(Duration.ofMinutes(90));

    assertThat(clock.now()).isEqualTo(Instant.parse("2026-12-08T13:30:00Z"));
  }

  @Test
  void refusesToRunBackwards() {
    FakeClock clock = new FakeClock(START);

    assertThatIllegalArgumentException()
        .isThrownBy(() -> clock.advance(Duration.ofSeconds(-1)))
        .withMessageContaining("PT-1S");
  }

  @Test
  void keepsItsTimeAfterRefusingToRunBackwards() {
    FakeClock clock = new FakeClock(START);

    var _ = catchThrowable(() -> clock.advance(Duration.ofSeconds(-1)));

    assertThat(clock.now()).isEqualTo(START);
  }
}
