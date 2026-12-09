// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.TokenBucket;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link TokenBucket} keeps. A concrete subclass runs it against one
 * implementation: {@link #newTokenBucket()} returns a full bucket of {@link #QUOTA} tokens a minute
 * that no other test shares, and {@link #eventually} lets the time of that bucket pass.
 */
public abstract class TokenBucketContract {

  /** The tokens a minute of the bucket, which is also its capacity. */
  protected static final int QUOTA = 10;

  private static final Duration INTERVAL = Duration.ofMinutes(1).dividedBy(QUOTA);
  private static final Duration RETRY_AFTER = Duration.ofSeconds(2);

  /** Returns a full bucket of {@link #QUOTA} tokens a minute that no other test shares. */
  protected abstract TokenBucket newTokenBucket();

  /**
   * Lets {@code duration} pass for the bucket and returns whether {@code condition} then holds,
   * polling with a deadline where the time of the bucket cannot be advanced by hand.
   */
  protected abstract boolean eventually(Duration duration, BooleanSupplier condition);

  @Test
  void fullBucketGivesTheWholeQuotaWithoutWaiting() {
    TokenBucket bucket = newTokenBucket();

    assertThat(IntStream.range(0, QUOTA).mapToObj(_ -> bucket.take())).containsOnly(Duration.ZERO);
  }

  @Test
  void beyondTheQuotaReturnsHowLongUntilTheNextToken() {
    TokenBucket bucket = emptied();

    assertThat(bucket.take()).isPositive().isLessThanOrEqualTo(INTERVAL);
  }

  @Test
  void nextTokenComesAfterTheWaitItReturned() {
    TokenBucket bucket = emptied();

    Duration wait = bucket.take();

    assertThat(eventually(wait, () -> bucket.take().isZero())).isTrue();
  }

  @Test
  void takeThatWaitsTakesNoToken() {
    TokenBucket bucket = emptied();
    assertThat(takeAgainOnceRefilled(bucket)).isPositive();
  }

  @Test
  void drainingForRetryAfterMakesTheNextTokenWaitThatLong() {
    TokenBucket bucket = newTokenBucket();

    bucket.drainFor(RETRY_AFTER);

    assertThat(bucket.take())
        .isGreaterThan(RETRY_AFTER.minus(INTERVAL.dividedBy(QUOTA)))
        .isLessThanOrEqualTo(RETRY_AFTER);
  }

  @Test
  void nextTokenComesOnceTheRetryAfterPasses() {
    TokenBucket bucket = newTokenBucket();

    bucket.drainFor(RETRY_AFTER);

    assertThat(eventually(RETRY_AFTER, () -> bucket.take().isZero())).isTrue();
  }

  @Test
  void drainingForLessThanTheWaitKeepsTheWait() {
    TokenBucket bucket = emptied();

    bucket.drainFor(Duration.ofSeconds(1));

    assertThat(bucket.take()).isGreaterThan(INTERVAL.minus(INTERVAL.dividedBy(QUOTA)));
  }

  private Duration takeAgainOnceRefilled(TokenBucket bucket) {
    Duration wait = bucket.take();
    if (!eventually(wait, () -> bucket.take().isZero())) {
      return Duration.ZERO;
    }
    return bucket.take();
  }

  private TokenBucket emptied() {
    TokenBucket bucket = newTokenBucket();
    IntStream.range(0, QUOTA).forEach(_ -> bucket.take());
    return bucket;
  }
}
