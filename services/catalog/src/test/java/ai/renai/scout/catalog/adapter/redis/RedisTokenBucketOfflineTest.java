// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.domain.TokenBucket;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Duration;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

class RedisTokenBucketOfflineTest {

  private static final int NOTHING_LISTENS = 9;

  static Stream<Consumer<TokenBucket>> uses() {
    return Stream.of(TokenBucket::take, bucket -> bucket.drainFor(Duration.ofSeconds(1)));
  }

  @ParameterizedTest
  @MethodSource("uses")
  void failsWithTokenBucketUnreachableWhenRedisCannotBeReached(Consumer<TokenBucket> use) {
    assertThat(failure(use).failure()).isEqualTo("token-bucket-unreachable");
  }

  @ParameterizedTest
  @MethodSource("uses")
  void neverCarriesTheKeyInTheFailureNorItsCauses(Consumer<TokenBucket> use) {
    StringWriter trace = new StringWriter();
    failure(use).printStackTrace(new PrintWriter(trace));

    assertThat(trace.toString()).doesNotContain("secret");
  }

  @ParameterizedTest
  @CsvSource({"0, PT1M", "-1, PT1M", "10, PT0.009S"})
  void rejectsBucketWithoutPositiveCapacityOrOneMillisecondToEachToken(
      int capacity, Duration period) {
    LettuceConnectionFactory connections =
        new LettuceConnectionFactory(
            new RedisStandaloneConfiguration("localhost", NOTHING_LISTENS));
    StringRedisTemplate redis = new StringRedisTemplate(connections);

    assertThatThrownBy(() -> new RedisTokenBucket(redis, "secret-key", capacity, period))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static DataProviderFailure failure(Consumer<TokenBucket> use) {
    LettuceConnectionFactory connections =
        new LettuceConnectionFactory(
            new RedisStandaloneConfiguration("localhost", NOTHING_LISTENS));
    connections.afterPropertiesSet();
    connections.start();
    TokenBucket bucket =
        new RedisTokenBucket(
            new StringRedisTemplate(connections), "secret-key", 10, Duration.ofMinutes(1));
    try {
      return catchThrowableOfType(DataProviderFailure.class, () -> use.accept(bucket));
    } finally {
      connections.destroy();
    }
  }
}
