// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.Clock;
import ai.renai.scout.catalog.domain.TokenBucket;
import java.time.Duration;
import java.time.Instant;

/**
 * In-memory {@link TokenBucket} on the time of a {@link Clock}: it starts full and refills one
 * token each period divided by the capacity, as the bucket in Redis does on the time of its server.
 */
public final class FakeTokenBucket implements TokenBucket {

  private final Clock clock;
  private final long interval;
  private final long capacity;
  private long credit;
  private Instant updatedAt;

  /**
   * Creates a full bucket of {@code capacity} tokens each {@code period}, on {@code clock}.
   *
   * @throws IllegalArgumentException if {@code capacity} is not positive or {@code period} gives
   *     less than a millisecond to each token, as the bucket in Redis rejects
   */
  public FakeTokenBucket(Clock clock, int capacity, Duration period) {
    if (capacity <= 0 || period.dividedBy(capacity).toMillis() <= 0) {
      throw new IllegalArgumentException(
          "a bucket needs a positive capacity and a millisecond to each token, not "
              + capacity
              + " each "
              + period);
    }
    this.clock = clock;
    this.interval = period.dividedBy(capacity).toMillis();
    this.capacity = capacity * interval;
    this.credit = this.capacity;
    this.updatedAt = clock.now();
  }

  @Override
  public synchronized Duration take() {
    refill();
    if (credit >= interval) {
      credit -= interval;
      return Duration.ZERO;
    }
    return Duration.ofMillis(interval - credit);
  }

  @Override
  public synchronized void drainFor(Duration retryAfter) {
    refill();
    credit = Math.min(credit, interval - retryAfter.toMillis());
  }

  private void refill() {
    Instant now = clock.now();
    credit = Math.min(capacity, credit + Duration.between(updatedAt, now).toMillis());
    updatedAt = now;
  }
}
