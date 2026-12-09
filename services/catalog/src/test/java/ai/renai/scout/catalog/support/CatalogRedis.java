// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import org.junit.jupiter.api.Tag;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/** The Redis of the Compose file. */
@Tag("integration")
public final class CatalogRedis {

  private static final int REDIS_PORT = 6379;

  private final GenericContainer<?> redis;

  /** Creates the Redis, not started yet. */
  public CatalogRedis() {
    redis =
        new GenericContainer<>(DockerImageName.parse(ComposeFile.root().image("redis")))
            .withExposedPorts(REDIS_PORT)
            .waitingFor(Wait.forLogMessage(".*Ready to accept connections.*\\n", 1));
  }

  /** Returns the Redis, for the test to start and stop. */
  public GenericContainer<?> container() {
    return redis;
  }

  /** Returns the host of the Redis, as the service configures it. */
  public String host() {
    return redis.getHost();
  }

  /** Returns the port of the Redis, as the service configures it. */
  public int port() {
    return redis.getMappedPort(REDIS_PORT);
  }

  /** Returns a started connection factory to the Redis, for the test to destroy. */
  public LettuceConnectionFactory connections() {
    LettuceConnectionFactory connections =
        new LettuceConnectionFactory(new RedisStandaloneConfiguration(host(), port()));
    connections.afterPropertiesSet();
    connections.start();
    return connections;
  }
}
