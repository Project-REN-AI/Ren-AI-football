// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog;

import ai.renai.scout.catalog.adapter.ingestion.IngestionProperties;
import ai.renai.scout.catalog.adapter.ingestion.IngestionRawRecordSource;
import ai.renai.scout.catalog.adapter.ingestion.MatchLinkProperties;
import ai.renai.scout.catalog.adapter.kafka.IngestionBatchIngestedListener;
import ai.renai.scout.catalog.domain.CatalogChangedHandler;
import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.CatalogSyncStore;
import ai.renai.scout.catalog.domain.Clock;
import ai.renai.scout.catalog.domain.IdGenerator;
import ai.renai.scout.catalog.domain.MatchLinkManagement;
import ai.renai.scout.catalog.domain.MatchLinkStore;
import ai.renai.scout.catalog.domain.MatchLinking;
import ai.renai.scout.catalog.domain.Pause;
import ai.renai.scout.catalog.domain.RawRecordSource;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Wires the Match Link once the service has the base URL of the ingestion and the context has a
 * {@link CatalogStore}, a {@link CatalogSyncStore} and a {@link MatchLinkStore}, including those
 * {@link CatalogPortsAutoConfiguration} declares: the Raw Records come from the read API of the
 * ingestion, unless the context already has a {@link RawRecordSource}, and the Ingestion Batches
 * from Kafka, once the service has its bootstrap servers. The management port serves the links
 * through {@link MatchLinkManagement}.
 */
@AutoConfiguration(after = CatalogPortsAutoConfiguration.class)
@ConditionalOnProperty("ingestion.api.base-url")
@ConditionalOnBean({CatalogStore.class, CatalogSyncStore.class, MatchLinkStore.class})
@EnableConfigurationProperties({IngestionProperties.class, MatchLinkProperties.class})
public class MatchLinkAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean
  RawRecordSource rawRecordSource(IngestionProperties properties) {
    return new IngestionRawRecordSource(properties.api());
  }

  @Bean
  MatchLinking matchLinking(
      CatalogStore store,
      CatalogSyncStore syncs,
      MatchLinkStore links,
      RawRecordSource source,
      IdGenerator ids,
      Clock clock,
      CatalogChangedHandler changes,
      Pause pause,
      MatchLinkProperties properties) {
    return new MatchLinking(
        store,
        syncs,
        links,
        source,
        ids,
        clock,
        changes,
        properties.mappedSeasons(),
        properties.aliases(),
        pause,
        properties.retry().initialBackoff());
  }

  @Bean
  MatchLinkManagement matchLinkManagement(
      CatalogStore store, MatchLinkStore links, MatchLinking linking) {
    return new MatchLinkManagement(store, links, linking);
  }

  @Bean
  @ConditionalOnProperty("spring.kafka.bootstrap-servers")
  IngestionBatchIngestedListener ingestionBatchIngestedListener(
      MatchLinking linking, MeterRegistry meters) {
    return new IngestionBatchIngestedListener(linking, meters);
  }
}
