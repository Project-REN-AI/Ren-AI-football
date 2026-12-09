// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.redis;

import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.domain.TokenBucket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * {@link TokenBucket} in Redis, shared by every replica that calls the Data Provider with the same
 * API key. One atomic Lua script refills and takes on the time of the Redis server, never on the
 * time of the replica, and keeps the bucket under a SHA-256 of the key, never the key itself.
 */
public final class RedisTokenBucket implements TokenBucket {

  private static final RedisScript<Long> SCRIPT =
      RedisScript.of(new ClassPathResource("redis/token-bucket.lua"), Long.class);
  private static final String KEY_PREFIX = "catalog:token-bucket:";

  private final StringRedisTemplate redis;
  private final List<String> keys;
  private final String interval;
  private final String capacity;

  /**
   * Creates the bucket of {@code capacity} tokens each {@code period} for the calls made with
   * {@code apiKey}, kept in {@code redis}.
   *
   * @throws IllegalArgumentException if {@code capacity} is not positive or {@code period} gives
   *     less than a millisecond to each token
   */
  public RedisTokenBucket(StringRedisTemplate redis, String apiKey, int capacity, Duration period) {
    if (capacity <= 0 || period.dividedBy(capacity).toMillis() <= 0) {
      throw new IllegalArgumentException(
          "a bucket needs a positive capacity and a millisecond to each token, not "
              + capacity
              + " each "
              + period);
    }
    this.redis = redis;
    this.keys = List.of(KEY_PREFIX + sha256(apiKey));
    this.interval = String.valueOf(period.dividedBy(capacity).toMillis());
    this.capacity = String.valueOf(capacity);
  }

  private static String sha256(String apiKey) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(apiKey.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("the platform lacks SHA-256", e);
    }
  }

  @Override
  public Duration take() {
    return Duration.ofMillis(run("take", "0"));
  }

  @Override
  public void drainFor(Duration retryAfter) {
    run("drain", String.valueOf(retryAfter.toMillis()));
  }

  private long run(String operation, String retryAfter) {
    try {
      return Objects.requireNonNull(
          redis.execute(SCRIPT, keys, interval, capacity, operation, retryAfter),
          "Redis answers a script outside a pipeline or transaction");
    } catch (DataAccessException e) {
      throw new DataProviderFailure(
          "token-bucket-unreachable",
          "could not " + operation + " in the token bucket in Redis",
          e);
    }
  }
}
