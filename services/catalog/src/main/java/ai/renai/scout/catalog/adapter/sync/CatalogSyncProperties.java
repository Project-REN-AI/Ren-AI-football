// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.sync;

import java.time.Duration;
import java.time.LocalTime;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The {@code catalog-sync.*} configuration of the Catalog Sync: the {@code competitions} it syncs,
 * by their codes in the Data Provider, by default the twelve of the free plan of football-data.org;
 * the time of day, in UTC, of the scheduled sync; how often the service checks whether that time
 * has come; and how often it checks whether the lock of a running sync is due for renewal.
 */
@ConfigurationProperties("catalog-sync")
public record CatalogSyncProperties(
    @DefaultValue({"WC", "CL", "BL1", "DED", "BSA", "PD", "FL1", "ELC", "PPL", "EC", "SA", "PL"})
        List<String> competitions,
    @DefaultValue("04:17") LocalTime dailyAt,
    @DefaultValue("PT1M") Duration checkInterval,
    @DefaultValue("PT1S") Duration lockCheckInterval) {}
