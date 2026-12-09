// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.redis;

import ai.renai.scout.catalog.domain.CatalogLock;
import ai.renai.scout.catalog.domain.CatalogLockFailure;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisStringCommands.SetOption;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.core.types.Expiration;

/**
 * {@link CatalogLock} in Redis, one key whose value is the token of its owner. The lock is taken
 * with {@code SET NX PX}; renewal and release are each one Lua script that changes the key only
 * when it still holds the token of the owner.
 */
public final class RedisCatalogLock implements CatalogLock {

  private static final RedisScript<Long> RENEW_SCRIPT =
      RedisScript.of(new ClassPathResource("redis/catalog-lock-renew.lua"), Long.class);
  private static final RedisScript<Long> RELEASE_SCRIPT =
      RedisScript.of(new ClassPathResource("redis/catalog-lock-release.lua"), Long.class);
  private static final String DEFAULT_KEY = "catalog:lock";

  private final StringRedisTemplate redis;
  private final String key;
  private final List<String> keys;
  private final Duration timeToLive;

  /**
   * Creates the lock of the catalog, kept in {@code redis}, that lasts {@code ttl} without a
   * renewal.
   *
   * @throws IllegalArgumentException if {@code ttl} is shorter than a millisecond
   */
  public RedisCatalogLock(StringRedisTemplate redis, Duration ttl) {
    this(redis, DEFAULT_KEY, ttl);
  }

  /**
   * Creates a lock kept in {@code redis} under {@code key}, apart from the lock of the catalog,
   * that lasts {@code ttl} without a renewal.
   *
   * @throws IllegalArgumentException if {@code ttl} is shorter than a millisecond
   */
  public RedisCatalogLock(StringRedisTemplate redis, String key, Duration ttl) {
    if (ttl.toMillis() <= 0) {
      throw new IllegalArgumentException("a lock needs a TTL of a millisecond or more, not " + ttl);
    }
    this.redis = redis;
    this.key = key;
    this.keys = List.of(key);
    this.timeToLive = ttl;
  }

  @Override
  public boolean acquire(UUID owner) {
    byte[] rawKey = key.getBytes(StandardCharsets.UTF_8);
    byte[] token = owner.toString().getBytes(StandardCharsets.UTF_8);
    return Boolean.TRUE.equals(
        reach(
            "acquire",
            () ->
                redis.execute(
                    (RedisCallback<Boolean>)
                        connection ->
                            connection
                                .stringCommands()
                                .set(
                                    rawKey,
                                    token,
                                    Expiration.milliseconds(timeToLive.toMillis()),
                                    SetOption.ifAbsent()))));
  }

  @Override
  public boolean renew(UUID owner) {
    return Objects.requireNonNull(
            reach(
                "renew",
                () ->
                    redis.execute(
                        RENEW_SCRIPT,
                        keys,
                        owner.toString(),
                        String.valueOf(timeToLive.toMillis()))),
            "Redis answers a script outside a pipeline or transaction")
        == 1;
  }

  @Override
  public void release(UUID owner) {
    var _ = reach("release", () -> redis.execute(RELEASE_SCRIPT, keys, owner.toString()));
  }

  private static <T> @Nullable T reach(String operation, Supplier<@Nullable T> command) {
    try {
      return command.get();
    } catch (DataAccessException e) {
      throw new CatalogLockFailure("could not " + operation + " the catalog lock in Redis", e);
    }
  }

  @Override
  public Duration ttl() {
    return timeToLive;
  }
}
