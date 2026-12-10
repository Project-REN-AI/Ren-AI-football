// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.CatalogCache;
import ai.renai.scout.catalog.domain.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * In-memory {@link CatalogCache} on the time of a {@link Clock}, with the TTL of 24 hours the
 * service gives the cache in Redis unless the test asks for another. The test can break it, so that
 * it behaves as a cache that cannot be reached: every lookup misses and nothing is filled nor
 * evicted.
 */
public final class FakeCatalogCache implements CatalogCache {

  private static final Duration CACHE_TTL = Duration.ofHours(24);

  private final Clock clock;
  private Duration ttl = CACHE_TTL;
  private final Map<Owner, Map<String, Entry>> values = new HashMap<>();
  private final Map<Owner, Long> generations = new HashMap<>();
  private boolean broken;

  /** Creates an empty cache on {@code clock}, with the TTL of the cache of the service. */
  public FakeCatalogCache(Clock clock) {
    this.clock = clock;
  }

  /** Makes each value filled from now on expire {@code timeToLive} after its fill. */
  public synchronized void expireAfter(Duration timeToLive) {
    ttl = timeToLive;
  }

  @Override
  public synchronized Lookup lookup(Owner owner, String key) {
    Entry entry = broken ? null : values.getOrDefault(owner, Map.of()).get(key);
    if (entry == null || !clock.now().isBefore(entry.expiresAt())) {
      return new Miss(owner, key, generation(owner));
    }
    return new Hit(entry.value());
  }

  @Override
  public synchronized void fill(Miss miss, String value) {
    if (!broken && miss.generation() == generation(miss.owner())) {
      values
          .computeIfAbsent(miss.owner(), _ -> new HashMap<>())
          .put(miss.key(), new Entry(value, clock.now().plus(ttl)));
    }
  }

  @Override
  public synchronized void evict(Set<Owner> owners) {
    if (broken) {
      return;
    }
    for (Owner owner : owners) {
      values.remove(owner);
      generations.merge(owner, 1L, Long::sum);
    }
  }

  /** Returns how many keys the cache keeps now, of every owner, expired or not. */
  public synchronized int size() {
    return values.values().stream().mapToInt(Map::size).sum();
  }

  /** Makes the cache behave, from now on, as one that cannot be reached. */
  public synchronized void breakDown() {
    broken = true;
  }

  /** Empties and repairs the cache, as a new cache. */
  public synchronized void clear() {
    values.clear();
    generations.clear();
    broken = false;
  }

  private long generation(Owner owner) {
    return generations.getOrDefault(owner, 0L);
  }

  private record Entry(String value, Instant expiresAt) {}
}
