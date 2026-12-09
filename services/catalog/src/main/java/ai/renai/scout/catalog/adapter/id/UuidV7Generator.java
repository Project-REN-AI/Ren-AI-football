// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.id;

import ai.renai.scout.catalog.domain.Clock;
import ai.renai.scout.catalog.domain.IdGenerator;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * {@link IdGenerator} of UUIDv7 (RFC 9562, section 5.7): the Unix milliseconds of {@code clock} in
 * the first 48 bits, a 12-bit counter in {@code rand_a} (section 6.2, method 1) and {@code random}
 * bits in {@code rand_b}. Within the same millisecond, or when the clock goes back, the counter
 * keeps the ids increasing; when it overflows, the id moves to the next millisecond.
 */
public final class UuidV7Generator implements IdGenerator {

  private static final int COUNTER_BITS = 12;
  private static final int MAX_COUNTER = (1 << COUNTER_BITS) - 1;
  private static final int MAX_FIRST_COUNTER = (1 << (COUNTER_BITS - 1)) - 1;
  private static final long VERSION_7 = 0x7000L;
  private static final long IETF_VARIANT = 0x8000_0000_0000_0000L;
  private static final long RAND_B = 0x3FFF_FFFF_FFFF_FFFFL;

  private final Clock clock;
  private final RandomGenerator random;
  private long millis = Long.MIN_VALUE;
  private int counter;

  /** Creates the generator that reads the time from {@code clock} and draws from {@code random}. */
  public UuidV7Generator(Clock clock, RandomGenerator random) {
    this.clock = clock;
    this.random = random;
  }

  @Override
  public synchronized UUID next() {
    long now = clock.now().toEpochMilli();
    if (now > millis) {
      millis = now;
      counter = random.nextInt(MAX_FIRST_COUNTER + 1);
    } else if (counter < MAX_COUNTER) {
      counter++;
    } else {
      millis++;
      counter = 0;
    }
    long mostSignificantBits = (millis << 16) | VERSION_7 | counter;
    long leastSignificantBits = IETF_VARIANT | (random.nextLong() & RAND_B);
    return new UUID(mostSignificantBits, leastSignificantBits);
  }
}
