// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog;

import ai.renai.scout.catalog.adapter.clock.SystemClock;
import ai.renai.scout.catalog.adapter.id.UuidV7Generator;
import ai.renai.scout.catalog.adapter.persistence.PostgresCatalogStore;
import ai.renai.scout.catalog.adapter.persistence.PostgresCatalogSyncStore;
import ai.renai.scout.catalog.adapter.sync.CatalogSyncLauncher;
import ai.renai.scout.catalog.adapter.sync.CatalogSyncProperties;
import ai.renai.scout.catalog.adapter.sync.DailySyncTicker;
import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.CatalogSyncRunner;
import ai.renai.scout.catalog.domain.CatalogSyncStore;
import ai.renai.scout.catalog.domain.Clock;
import ai.renai.scout.catalog.domain.CompetitionCatalog;
import ai.renai.scout.catalog.domain.DailySchedule;
import ai.renai.scout.catalog.domain.DataProvider;
import ai.renai.scout.catalog.domain.IdGenerator;
import java.security.SecureRandom;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the ports of the domain to their adapters. Each adapter backs off when the context already
 * has a bean of its port, such as a Fake that a test imports; the catalog store and the sync store
 * need the {@link DataSource} of the Postgres database. The Catalog Sync is wired only once the
 * context has a {@link DataProvider}; until then the service neither syncs nor serves the sync on
 * its management port.
 */
@AutoConfiguration(after = DataSourceAutoConfiguration.class)
public class CatalogPortsAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean
  Clock clock() {
    return new SystemClock();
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
  CompetitionCatalog competitionCatalog(CatalogStore store, IdGenerator ids) {
    return new CompetitionCatalog(store, ids);
  }

  @Bean
  @ConditionalOnMissingBean
  @ConditionalOnBean(DataSource.class)
  CatalogSyncStore catalogSyncStore(DataSource dataSource) {
    return new PostgresCatalogSyncStore(dataSource);
  }

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnBean({DataProvider.class, CatalogSyncStore.class})
  @EnableConfigurationProperties(CatalogSyncProperties.class)
  static class CatalogSyncConfiguration {

    @Bean
    CatalogSyncRunner catalogSyncRunner(
        CompetitionCatalog catalog,
        DataProvider dataProvider,
        CatalogSyncStore syncs,
        Clock clock,
        IdGenerator ids,
        CatalogSyncProperties properties) {
      return new CatalogSyncRunner(
          catalog,
          dataProvider,
          syncs,
          clock,
          ids,
          properties.competitions(),
          new DailySchedule(properties.dailyAt()));
    }

    @Bean
    CatalogSyncLauncher catalogSyncLauncher(CatalogSyncRunner runner) {
      return new CatalogSyncLauncher(runner);
    }

    @Bean
    DailySyncTicker dailySyncTicker(CatalogSyncRunner runner, CatalogSyncProperties properties) {
      return new DailySyncTicker(runner, properties.checkInterval());
    }
  }
}
