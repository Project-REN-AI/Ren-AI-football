// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.domain.CatalogCache;
import ai.renai.scout.catalog.domain.CatalogCache.Miss;
import ai.renai.scout.catalog.domain.CatalogCache.Owner;
import ai.renai.scout.catalog.domain.CatalogLock;
import ai.renai.scout.catalog.support.CatalogRedis;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Tag("integration")
@Testcontainers
@SpringBootTest(webEnvironment = WebEnvironment.NONE)
@Import({
  FakeCatalogStore.class,
  FakeCatalogSyncStore.class,
  FakeClock.class,
  FakeIdGenerator.class
})
@Execution(ExecutionMode.SAME_THREAD)
@DirtiesContext
class CatalogRedisStallTest {

  private static final String STALL = "1500";
  private static final UUID OWNER = UUID.fromString("01900000-0000-7000-8000-0000000000d1");
  private static final CatalogRedis REDIS = new CatalogRedis();

  @Container static final GenericContainer<?> CONTAINER = REDIS.container();

  private static LettuceConnectionFactory connections;
  private static StringRedisTemplate operator;

  @Autowired private CatalogLock lock;
  @Autowired private CatalogCache cache;

  @DynamicPropertySource
  static void redisOfTheContainer(DynamicPropertyRegistry registry) {
    registry.add("spring.data.redis.host", REDIS::host);
    registry.add("spring.data.redis.port", REDIS::port);
  }

  @BeforeAll
  static void connectTheOperator() {
    connections = REDIS.connections();
    operator = new StringRedisTemplate(connections);
  }

  @AfterAll
  static void disconnectTheOperator() {
    connections.destroy();
  }

  @Test
  void lockRenewalOutlastsRedisStallingLongerThanTheTimeoutOfTheCache() {
    lock.acquire(OWNER);
    stallRedis("WRITE");

    assertThat(lock.renew(OWNER)).isTrue();
  }

  @Test
  void lookupWhileRedisStallsMissesWithoutWaitingForIt() {
    stallRedis("ALL");

    CatalogCache.Lookup lookup =
        await()
            .atMost(Duration.ofMillis(1200))
            .pollDelay(Duration.ZERO)
            .until(() -> cache.lookup(Owner.competitions(), "/competitions"), _ -> true);

    assertThat(lookup).isInstanceOf(Miss.class);
  }

  private static void stallRedis(String mode) {
    var _ =
        operator.execute(
            (RedisCallback<@Nullable Object>)
                connection ->
                    connection.execute(
                        "CLIENT",
                        "PAUSE".getBytes(StandardCharsets.UTF_8),
                        STALL.getBytes(StandardCharsets.UTF_8),
                        mode.getBytes(StandardCharsets.UTF_8)));
  }
}
