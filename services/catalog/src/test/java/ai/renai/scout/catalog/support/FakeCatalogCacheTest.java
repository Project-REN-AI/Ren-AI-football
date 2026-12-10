// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.CatalogCache;
import java.time.Duration;
import java.util.function.BooleanSupplier;

class FakeCatalogCacheTest extends CatalogCacheContract {

  private static final Duration STEP = Duration.ofSeconds(1);

  private final FakeClock clock = new FakeClock();

  @Override
  protected CatalogCache newCache(Duration ttl) {
    FakeCatalogCache cache = new FakeCatalogCache(clock);
    cache.expireAfter(ttl);
    return cache;
  }

  @Override
  protected boolean eventually(Duration duration, BooleanSupplier condition) {
    for (Duration passed = Duration.ZERO;
        passed.compareTo(duration.plus(STEP)) <= 0;
        passed = passed.plus(STEP)) {
      if (condition.getAsBoolean()) {
        return true;
      }
      clock.advance(STEP);
    }
    return false;
  }
}
