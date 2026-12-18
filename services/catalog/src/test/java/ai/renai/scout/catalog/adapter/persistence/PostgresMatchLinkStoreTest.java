// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.persistence;

import ai.renai.scout.catalog.domain.MatchLinkStore;
import ai.renai.scout.catalog.support.CatalogPostgres;
import ai.renai.scout.catalog.support.MatchLinkStoreContract;
import org.junit.jupiter.api.Tag;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Tag("integration")
@Testcontainers
class PostgresMatchLinkStoreTest extends MatchLinkStoreContract {

  private static final CatalogPostgres POSTGRES = new CatalogPostgres();

  @Container static final PostgreSQLContainer CONTAINER = POSTGRES.container();

  @Override
  protected MatchLinkStore newMatchLinkStore() {
    String database = POSTGRES.newDatabase();
    POSTGRES.migrate(database);
    return new PostgresMatchLinkStore(POSTGRES.dataSource(database, CatalogPostgres.ROLE));
  }
}
