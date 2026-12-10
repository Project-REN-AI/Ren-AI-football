// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog;

import ai.renai.scout.catalog.adapter.footballdata.FootballDataOrgDataProvider;
import ai.renai.scout.catalog.adapter.sync.CatalogSyncLauncher;
import ai.renai.scout.catalog.adapter.sync.CatalogSyncProperties;
import ai.renai.scout.catalog.adapter.sync.Ticker;
import ai.renai.scout.catalog.domain.CatalogChangedHandler;
import ai.renai.scout.catalog.domain.CatalogLock;
import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.CatalogSyncRunner;
import ai.renai.scout.catalog.domain.CatalogSyncStore;
import ai.renai.scout.catalog.domain.Clock;
import ai.renai.scout.catalog.domain.CompetitionCatalog;
import ai.renai.scout.catalog.domain.DailySchedule;
import ai.renai.scout.catalog.domain.DataProvider;
import ai.renai.scout.catalog.domain.DataProviderPurge;
import ai.renai.scout.catalog.domain.IdGenerator;
import java.util.Set;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Wires the Catalog Sync and the purge of each Data Provider the service knows once the context has
 * a {@link DataProvider} and a {@link CatalogSyncStore}, including those {@link
 * CatalogPortsAutoConfiguration} declares; until then the service neither syncs, nor purges, nor
 * serves either on its management port.
 */
@AutoConfiguration(after = CatalogPortsAutoConfiguration.class)
@ConditionalOnBean({DataProvider.class, CatalogSyncStore.class})
@EnableConfigurationProperties(CatalogSyncProperties.class)
public class CatalogSyncAutoConfiguration {

  @Bean
  CatalogSyncRunner catalogSyncRunner(
      CompetitionCatalog catalog,
      DataProvider dataProvider,
      CatalogSyncStore syncs,
      CatalogLock lock,
      Clock clock,
      IdGenerator ids,
      CatalogSyncProperties properties) {
    return new CatalogSyncRunner(
        catalog,
        dataProvider,
        syncs,
        lock,
        clock,
        ids,
        properties.competitions(),
        new DailySchedule(properties.dailyAt()));
  }

  @Bean
  DataProviderPurge dataProviderPurge(
      CatalogStore store,
      CatalogLock lock,
      Clock clock,
      IdGenerator ids,
      CatalogChangedHandler changes) {
    return new DataProviderPurge(
        store, lock, clock, ids, changes, Set.of(FootballDataOrgDataProvider.DATA_PROVIDER));
  }

  @Bean
  CatalogSyncLauncher catalogSyncLauncher(CatalogSyncRunner runner) {
    return new CatalogSyncLauncher(runner);
  }

  @Bean
  Ticker dailySyncTicker(CatalogSyncRunner runner, CatalogSyncProperties properties) {
    return new Ticker("catalog-sync-tick", runner::runScheduledIfDue, properties.checkInterval());
  }

  @Bean
  Ticker catalogLockRenewalTicker(CatalogSyncRunner runner, CatalogSyncProperties properties) {
    return new Ticker(
        "catalog-lock-renewal", runner::renewLocksIfDue, properties.lockCheckInterval());
  }
}
