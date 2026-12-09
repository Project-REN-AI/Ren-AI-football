// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.IdGenerator;
import java.util.UUID;

/**
 * {@link IdGenerator} that counts: its first id is {@code 01900000-0000-7000-8000-000000000001},
 * the next one ends in {@code 2}, and so on.
 */
public final class FakeIdGenerator implements IdGenerator {

  private static final long MOST_SIGNIFICANT_BITS = 0x0190_0000_0000_7000L;
  private static final long IETF_VARIANT = 0x8000_0000_0000_0000L;

  private long drawn;

  @Override
  public synchronized UUID next() {
    drawn++;
    return new UUID(MOST_SIGNIFICANT_BITS, IETF_VARIANT | drawn);
  }
}
