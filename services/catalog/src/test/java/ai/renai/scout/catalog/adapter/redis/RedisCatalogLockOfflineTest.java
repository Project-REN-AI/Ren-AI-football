// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ai.renai.scout.catalog.domain.CatalogLock;
import ai.renai.scout.catalog.domain.CatalogLockFailure;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

class RedisCatalogLockOfflineTest {

  private static final int NOTHING_LISTENS = 9;
  private static final UUID OWNER = UUID.fromString("01900000-0000-7000-8000-00000000000a");

  static Stream<Consumer<CatalogLock>> uses() {
    return Stream.of(
        lock -> lock.acquire(OWNER), lock -> lock.renew(OWNER), lock -> lock.release(OWNER));
  }

  private final LettuceConnectionFactory connections =
      new LettuceConnectionFactory(new RedisStandaloneConfiguration("localhost", NOTHING_LISTENS));

  @AfterEach
  void disconnect() {
    connections.destroy();
  }

  @ParameterizedTest
  @MethodSource("uses")
  void failsWithCatalogLockFailureWhenRedisCannotBeReached(Consumer<CatalogLock> use) {
    connections.afterPropertiesSet();
    connections.start();
    CatalogLock lock =
        new RedisCatalogLock(new StringRedisTemplate(connections), Duration.ofSeconds(60));

    assertThat(catchThrowable(() -> use.accept(lock))).isInstanceOf(CatalogLockFailure.class);
  }
}
