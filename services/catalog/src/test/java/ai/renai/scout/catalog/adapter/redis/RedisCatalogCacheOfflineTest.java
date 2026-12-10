// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.redis;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.CatalogCache;
import ai.renai.scout.catalog.domain.CatalogCache.Miss;
import ai.renai.scout.catalog.domain.CatalogCache.Owner;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

class RedisCatalogCacheOfflineTest {

  private static final int NOTHING_LISTENS = 9;
  private static final String KEY = "/competitions?limit=50&offset=0";
  private static final String FAILURES = "catalog.cache.failures";
  private static final String OPERATION = "operation";

  private final LettuceConnectionFactory connections =
      new LettuceConnectionFactory(new RedisStandaloneConfiguration("localhost", NOTHING_LISTENS));
  private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
  private CatalogCache cache;

  @BeforeEach
  void connect() {
    connections.afterPropertiesSet();
    connections.start();
    cache =
        new RedisCatalogCache(new StringRedisTemplate(connections), Duration.ofHours(24), meters);
  }

  @AfterEach
  void disconnect() {
    connections.destroy();
  }

  @Test
  void everyOperationGoesOnWithoutRedisAndCountsItsFailure() {
    CatalogCache.Lookup lookup = cache.lookup(Owner.competitions(), KEY);
    cache.fill((Miss) lookup, "{}");
    cache.evict(Set.of(Owner.competitions()));

    assertThat(
            List.of(
                lookup instanceof Miss,
                meters.counter(FAILURES, OPERATION, "lookup").count(),
                meters.counter(FAILURES, OPERATION, "evict").count()))
        .containsExactly(true, 1.0, 1.0);
  }
}
