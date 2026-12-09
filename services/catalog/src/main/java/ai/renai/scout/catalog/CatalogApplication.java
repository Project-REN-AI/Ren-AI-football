// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Entry point of the catalog service. */
@SpringBootApplication
public class CatalogApplication {

  /** Starts the Spring application context. */
  public static void main(String[] args) {
    SpringApplication.run(CatalogApplication.class, args);
  }
}
