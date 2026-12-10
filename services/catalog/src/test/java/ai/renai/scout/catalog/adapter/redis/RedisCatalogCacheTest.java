// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.domain.CatalogCache;
import ai.renai.scout.catalog.domain.CatalogCache.Miss;
import ai.renai.scout.catalog.domain.CatalogCache.Owner;
import ai.renai.scout.catalog.support.CatalogCacheContract;
import ai.renai.scout.catalog.support.CatalogRedis;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.awaitility.core.ConditionTimeoutException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Tag("integration")
@Testcontainers
class RedisCatalogCacheTest extends CatalogCacheContract {

  private static final Duration DAY = Duration.ofHours(24);
  private static final Duration POLL_MARGIN = Duration.ofSeconds(2);
  private static final Duration POLL_INTERVAL = Duration.ofMillis(100);
  private static final String KEY = "/players/01900000-0000-7000-8000-000000000041";
  private static final Owner LISTING = Owner.competitions();
  private static final AtomicInteger PREFIXES = new AtomicInteger();
  private static final CatalogRedis REDIS = new CatalogRedis();

  @Container static final GenericContainer<?> CONTAINER = REDIS.container();

  private static LettuceConnectionFactory connections;
  private static StringRedisTemplate redis;

  @BeforeAll
  static void connect() {
    connections = REDIS.connections();
    redis = new StringRedisTemplate(connections);
  }

  @AfterAll
  static void disconnect() {
    connections.destroy();
  }

  @Override
  protected CatalogCache newCache(Duration ttl) {
    return cache(ttl);
  }

  @Override
  protected boolean eventually(Duration duration, BooleanSupplier condition) {
    try {
      await()
          .atMost(duration.plus(POLL_MARGIN))
          .pollInterval(POLL_INTERVAL)
          .until(condition::getAsBoolean);
      return true;
    } catch (ConditionTimeoutException _) {
      return false;
    }
  }

  private static RedisCatalogCache cache(Duration ttl) {
    return new RedisCatalogCache(
        redis, "test:cache:" + PREFIXES.incrementAndGet() + ":", ttl, new SimpleMeterRegistry());
  }

  @Test
  void cacheOfTheCatalogKeepsEachValueForOneDay() {
    CatalogCache cache = new RedisCatalogCache(redis, DAY, new SimpleMeterRegistry());
    cache.fill((Miss) cache.lookup(LISTING, KEY), "{}");

    Long ttl = redis.getExpire("catalog:cache:entry:competitions:" + KEY, TimeUnit.MILLISECONDS);

    assertThat(Duration.ofMillis(ttl)).isBetween(DAY.minusMinutes(1), DAY);
  }

  @Test
  void rejectsTtlShorterThanOneMillisecond() {
    assertThatThrownBy(() -> cache(Duration.ofNanos(999_999)))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
