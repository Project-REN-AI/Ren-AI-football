// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.redis;

import ai.renai.scout.catalog.domain.CatalogCache;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * {@link CatalogCache} in Redis. Each value is a key with the TTL of the cache, listed in a set of
 * its owner; each owner has a generation that every eviction increments, so that a fill checks, in
 * one Lua script, that the owner was not evicted since the miss. A failure of Redis is logged and
 * counted in {@code catalog.cache.failures}, by operation, and the lookup misses, under a
 * generation no fill accepts; each lookup is counted in {@code catalog.cache.lookups}, by outcome.
 */
public final class RedisCatalogCache implements CatalogCache {

  private static final Logger LOGGER = LoggerFactory.getLogger(RedisCatalogCache.class);
  private static final RedisScript<Long> FILL_SCRIPT =
      RedisScript.of(new ClassPathResource("redis/catalog-cache-fill.lua"), Long.class);
  private static final RedisScript<Long> EVICT_SCRIPT =
      RedisScript.of(new ClassPathResource("redis/catalog-cache-evict.lua"), Long.class);
  private static final String DEFAULT_PREFIX = "catalog:cache:";
  private static final long UNKNOWN_GENERATION = -1;
  private static final String FAILURES = "catalog.cache.failures";
  private static final String LOOKUPS = "catalog.cache.lookups";

  private final StringRedisTemplate redis;
  private final String prefix;
  private final String timeToLive;
  private final Counter hits;
  private final Counter misses;
  private final MeterRegistry meters;

  /**
   * Creates the cache of the catalog, kept in {@code redis}, whose values expire {@code ttl} after
   * their fill, and counted in {@code meters}.
   *
   * @throws IllegalArgumentException if {@code ttl} is shorter than a millisecond
   */
  public RedisCatalogCache(StringRedisTemplate redis, Duration ttl, MeterRegistry meters) {
    this(redis, DEFAULT_PREFIX, ttl, meters);
  }

  /**
   * Creates a cache kept in {@code redis} under the keys that start with {@code prefix}, apart from
   * the cache of the catalog, whose values expire {@code ttl} after their fill, and counted in
   * {@code meters}.
   *
   * @throws IllegalArgumentException if {@code ttl} is shorter than a millisecond
   */
  public RedisCatalogCache(
      StringRedisTemplate redis, String prefix, Duration ttl, MeterRegistry meters) {
    if (ttl.toMillis() <= 0) {
      throw new IllegalArgumentException(
          "a cache needs a TTL of a millisecond or more, not " + ttl);
    }
    this.redis = redis;
    this.prefix = prefix;
    this.timeToLive = String.valueOf(ttl.toMillis());
    this.meters = meters;
    this.hits = Counter.builder(LOOKUPS).tag("outcome", "hit").register(meters);
    this.misses = Counter.builder(LOOKUPS).tag("outcome", "miss").register(meters);
  }

  @Override
  public Lookup lookup(Owner owner, String key) {
    List<String> found =
        reach(
            "lookup",
            () -> redis.opsForValue().multiGet(List.of(entry(owner, key), generation(owner))));
    if (found == null) {
      misses.increment();
      return new Miss(owner, key, UNKNOWN_GENERATION);
    }
    String value = found.get(0);
    if (value != null) {
      hits.increment();
      return new Hit(value);
    }
    misses.increment();
    String generation = found.get(1);
    return new Miss(owner, key, generation == null ? 0 : Long.parseLong(generation));
  }

  @Override
  public void fill(Miss miss, String value) {
    if (miss.generation() == UNKNOWN_GENERATION) {
      return;
    }
    var _ =
        reach(
            "fill",
            () ->
                redis.execute(
                    FILL_SCRIPT,
                    List.of(
                        generation(miss.owner()),
                        entry(miss.owner(), miss.key()),
                        index(miss.owner())),
                    String.valueOf(miss.generation()),
                    value,
                    timeToLive));
  }

  @Override
  public void evict(Set<Owner> owners) {
    if (owners.isEmpty()) {
      return;
    }
    List<String> keys = new ArrayList<>(owners.size() * 2);
    for (Owner owner : owners) {
      keys.add(index(owner));
      keys.add(generation(owner));
    }
    var _ = reach("evict", () -> redis.execute(EVICT_SCRIPT, keys, timeToLive));
  }

  private <T> @Nullable T reach(String operation, Supplier<@Nullable T> command) {
    try {
      return command.get();
    } catch (DataAccessException e) {
      Counter.builder(FAILURES).tag("operation", operation).register(meters).increment();
      LOGGER
          .atWarn()
          .addKeyValue("catalog.cache.operation", operation)
          .setCause(e)
          .log("catalog cache unreachable, the request goes on without it");
      return null;
    }
  }

  private String entry(Owner owner, String key) {
    return prefix + "entry:" + owner.name() + ":" + key;
  }

  private String index(Owner owner) {
    return prefix + "index:" + owner.name();
  }

  private String generation(Owner owner) {
    return prefix + "generation:" + owner.name();
  }
}
