// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The {@code football-data.*} configuration of the football-data.org Data Provider: the {@code
 * baseUrl} of its v4 API, the {@code apiKey} it sends in {@code X-Auth-Token}, blank when the
 * service has none, and how long it waits to connect and for each answer.
 */
@ConfigurationProperties("football-data")
public record FootballDataProperties(
    @DefaultValue("https://api.football-data.org/v4") URI baseUrl,
    @DefaultValue("") String apiKey,
    @DefaultValue("PT5S") Duration connectTimeout,
    @DefaultValue("PT10S") Duration readTimeout) {}
