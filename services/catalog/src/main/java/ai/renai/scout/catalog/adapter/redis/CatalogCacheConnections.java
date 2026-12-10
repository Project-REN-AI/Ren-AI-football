// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.redis;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import java.time.Duration;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Connections of the cache of the catalog to the Redis that {@code shared} reaches, apart from
 * those of the lock and the token bucket, so that the cache alone gives up on Redis after its own
 * short timeout, to connect and to answer, while the others keep the timeout of the service.
 */
public final class CatalogCacheConnections implements DisposableBean {

  private final LettuceConnectionFactory connections;

  /**
   * Opens connections to the Redis of {@code shared} that give up after {@code timeout}, to connect
   * and to answer each command.
   */
  public CatalogCacheConnections(LettuceConnectionFactory shared, Duration timeout) {
    connections =
        new LettuceConnectionFactory(
            shared.getStandaloneConfiguration(),
            LettuceClientConfiguration.builder()
                .commandTimeout(timeout)
                .clientOptions(
                    ClientOptions.builder()
                        .socketOptions(SocketOptions.builder().connectTimeout(timeout).build())
                        .build())
                .build());
    connections.afterPropertiesSet();
    connections.start();
  }

  /** Returns a template on these connections. */
  public StringRedisTemplate template() {
    return new StringRedisTemplate(connections);
  }

  @Override
  public void destroy() {
    connections.destroy();
  }
}
