// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.domain.TokenBucket;
import ai.renai.scout.catalog.support.CatalogRedis;
import ai.renai.scout.catalog.support.TokenBucketContract;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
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
class RedisTokenBucketTest extends TokenBucketContract {

  private static final Duration POLL_MARGIN = Duration.ofSeconds(2);
  private static final Duration POLL_INTERVAL = Duration.ofMillis(100);
  private static final Duration PERIOD = Duration.ofMinutes(1);
  private static final AtomicInteger KEYS = new AtomicInteger();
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
  protected TokenBucket newTokenBucket() {
    return bucket(newApiKey());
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

  @Test
  void replicasWithTheSameKeyShareTheQuota() {
    String apiKey = newApiKey();
    TokenBucket replica = bucket(apiKey);
    IntStream.range(0, QUOTA).forEach(_ -> replica.take());

    assertThat(bucket(apiKey).take()).isPositive();
  }

  @Test
  void eachKeyHasItsOwnQuota() {
    TokenBucket emptied = newTokenBucket();
    IntStream.range(0, QUOTA).forEach(_ -> emptied.take());

    assertThat(newTokenBucket().take()).isZero();
  }

  @Test
  void neverWritesTheKeyInClearIntoRedis() {
    String apiKey = newApiKey();

    bucket(apiKey).take();

    assertThat(redis.keys("*")).isNotEmpty().noneMatch(key -> key.contains(apiKey));
  }

  private static String newApiKey() {
    return "secret-key-" + KEYS.incrementAndGet();
  }

  private static TokenBucket bucket(String apiKey) {
    return new RedisTokenBucket(redis, apiKey, QUOTA, PERIOD);
  }
}
