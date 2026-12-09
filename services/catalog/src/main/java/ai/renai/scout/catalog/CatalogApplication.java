// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;

/**
 * Entry point of the catalog service. Scans every package of the service as {@code
 * SpringBootApplication} does, except {@code adapter.management}, whose beans live only in the
 * child context of the management port.
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@ManagementExcludingComponentScan
public class CatalogApplication {

  /** Starts the Spring application context. */
  public static void main(String[] args) {
    SpringApplication.run(CatalogApplication.class, args);
  }
}
