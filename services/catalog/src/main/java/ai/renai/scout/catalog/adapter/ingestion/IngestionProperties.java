// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.ingestion;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The {@code ingestion.*} configuration of what the catalog reads of the ingestion: its read {@code
 * api}. The service links matches only when it has the base URL of that API.
 */
@ConfigurationProperties("ingestion")
public record IngestionProperties(Api api) {

  /**
   * The read API of the ingestion: its {@code baseUrl} on the internal network and how long the
   * catalog waits to connect and for each answer.
   */
  public record Api(
      URI baseUrl,
      @DefaultValue("PT5S") Duration connectTimeout,
      @DefaultValue("PT10S") Duration readTimeout) {}
}
