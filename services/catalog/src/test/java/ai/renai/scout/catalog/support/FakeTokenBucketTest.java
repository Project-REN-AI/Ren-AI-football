// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.renai.scout.catalog.domain.TokenBucket;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FakeTokenBucketTest extends TokenBucketContract {

  private final FakeClock clock = new FakeClock();

  @Override
  protected TokenBucket newTokenBucket() {
    return new FakeTokenBucket(clock, QUOTA, Duration.ofMinutes(1));
  }

  @Override
  protected boolean eventually(Duration duration, BooleanSupplier condition) {
    clock.advance(duration);
    return condition.getAsBoolean();
  }

  @ParameterizedTest
  @CsvSource({"0, PT1M", "-1, PT1M", "10, PT0.009S"})
  void rejectsBucketWithoutPositiveCapacityOrOneMillisecondToEachToken(
      int capacity, Duration period) {
    assertThatThrownBy(() -> new FakeTokenBucket(clock, capacity, period))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
