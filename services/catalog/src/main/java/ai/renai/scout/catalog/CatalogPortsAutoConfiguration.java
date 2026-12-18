// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog;

import ai.renai.scout.catalog.adapter.clock.SystemClock;
import ai.renai.scout.catalog.adapter.clock.ThreadPause;
import ai.renai.scout.catalog.adapter.footballdata.FootballDataOrgDataProvider;
import ai.renai.scout.catalog.adapter.footballdata.FootballDataProperties;
import ai.renai.scout.catalog.adapter.footballdata.FootballDataQuotaProperties;
import ai.renai.scout.catalog.adapter.footballdata.FootballDataResilienceProperties;
import ai.renai.scout.catalog.adapter.id.UuidV7Generator;
import ai.renai.scout.catalog.adapter.persistence.PostgresCatalogStore;
import ai.renai.scout.catalog.adapter.persistence.PostgresCatalogSyncStore;
import ai.renai.scout.catalog.adapter.persistence.PostgresMatchLinkStore;
import ai.renai.scout.catalog.adapter.redis.CatalogCacheConnections;
import ai.renai.scout.catalog.adapter.redis.RedisCatalogCache;
import ai.renai.scout.catalog.adapter.redis.RedisCatalogLock;
import ai.renai.scout.catalog.adapter.redis.RedisTokenBucket;
import ai.renai.scout.catalog.domain.CatalogCache;
import ai.renai.scout.catalog.domain.CatalogChangedHandler;
import ai.renai.scout.catalog.domain.CatalogLock;
import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.CatalogSyncStore;
import ai.renai.scout.catalog.domain.Clock;
import ai.renai.scout.catalog.domain.CompetitionCatalog;
import ai.renai.scout.catalog.domain.DataProvider;
import ai.renai.scout.catalog.domain.IdGenerator;
import ai.renai.scout.catalog.domain.MatchLinkStore;
import ai.renai.scout.catalog.domain.Pause;
import ai.renai.scout.catalog.domain.TokenBucket;
import io.micrometer.core.instrument.MeterRegistry;
import java.security.SecureRandom;
import java.time.Duration;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Wires the ports of the domain to their adapters. Each adapter backs off when the context already
 * has a bean of its port, such as a Fake that a test imports; the catalog store, the sync store and
 * the store of the Match Links need the {@link DataSource} of the Postgres database. The Data
 * Provider is football-data.org, which the service reads only when it has the key, through the
 * token bucket of that key in Redis, with retry and a circuit breaker. The lock and the cache of
 * the catalog are in the same Redis; the cache reaches it on connections of its own, which give up
 * after 500 ms.
 */
@AutoConfiguration(after = {DataSourceAutoConfiguration.class, DataRedisAutoConfiguration.class})
@EnableConfigurationProperties({
  FootballDataProperties.class,
  FootballDataQuotaProperties.class,
  FootballDataResilienceProperties.class
})
public class CatalogPortsAutoConfiguration {

  // See ADR-0023
  private static final Duration CATALOG_LOCK_TTL = Duration.ofSeconds(60);

  // See ADR-0025
  private static final Duration CATALOG_CACHE_TTL = Duration.ofHours(24);
  private static final Duration CATALOG_CACHE_TIMEOUT = Duration.ofMillis(500);

  @Bean
  @ConditionalOnMissingBean
  Clock clock() {
    return new SystemClock();
  }

  @Bean
  @ConditionalOnMissingBean
  Pause pause() {
    return new ThreadPause();
  }

  @Bean
  @ConditionalOnMissingBean
  IdGenerator idGenerator(Clock clock) {
    return new UuidV7Generator(clock, new SecureRandom());
  }

  @Bean
  @ConditionalOnMissingBean
  @ConditionalOnBean(DataSource.class)
  CatalogStore catalogStore(DataSource dataSource) {
    return new PostgresCatalogStore(dataSource);
  }

  @Bean
  CompetitionCatalog competitionCatalog(
      CatalogStore store,
      CatalogSyncStore syncs,
      IdGenerator ids,
      Clock clock,
      CatalogChangedHandler changes) {
    return new CompetitionCatalog(store, syncs, ids, clock, changes);
  }

  @Bean
  @ConditionalOnMissingBean(CatalogCache.class)
  CatalogCacheConnections catalogCacheConnections(LettuceConnectionFactory shared) {
    return new CatalogCacheConnections(shared, CATALOG_CACHE_TIMEOUT);
  }

  @Bean
  @ConditionalOnMissingBean
  CatalogCache catalogCache(CatalogCacheConnections connections, MeterRegistry meters) {
    return new RedisCatalogCache(connections.template(), CATALOG_CACHE_TTL, meters);
  }

  @Bean
  CatalogChangedHandler catalogChangedHandler(CatalogCache cache) {
    return new CatalogChangedHandler(cache);
  }

  @Bean
  @ConditionalOnMissingBean
  @ConditionalOnBean(DataSource.class)
  MatchLinkStore matchLinkStore(DataSource dataSource) {
    return new PostgresMatchLinkStore(dataSource);
  }

  @Bean
  @ConditionalOnMissingBean
  @ConditionalOnBean(DataSource.class)
  CatalogSyncStore catalogSyncStore(DataSource dataSource) {
    return new PostgresCatalogSyncStore(dataSource);
  }

  @Bean
  @ConditionalOnMissingBean
  TokenBucket tokenBucket(
      StringRedisTemplate redis,
      FootballDataProperties properties,
      FootballDataQuotaProperties quota) {
    return new RedisTokenBucket(
        redis, properties.apiKey(), quota.perMinute(), Duration.ofMinutes(1));
  }

  @Bean
  @ConditionalOnMissingBean
  CatalogLock catalogLock(StringRedisTemplate redis) {
    return new RedisCatalogLock(redis, CATALOG_LOCK_TTL);
  }

  @Bean
  @ConditionalOnMissingBean
  DataProvider dataProvider(
      FootballDataProperties properties,
      TokenBucket bucket,
      FootballDataQuotaProperties quota,
      FootballDataResilienceProperties resilience) {
    return new FootballDataOrgDataProvider(properties, bucket, quota, resilience);
  }
}
