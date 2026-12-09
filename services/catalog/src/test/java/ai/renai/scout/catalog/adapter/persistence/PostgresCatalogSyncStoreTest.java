// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.persistence;

import ai.renai.scout.catalog.domain.CatalogSyncStore;
import ai.renai.scout.catalog.support.CatalogPostgres;
import ai.renai.scout.catalog.support.CatalogSyncStoreContract;
import org.junit.jupiter.api.Tag;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Tag("integration")
@Testcontainers
class PostgresCatalogSyncStoreTest extends CatalogSyncStoreContract {

  private static final CatalogPostgres POSTGRES = new CatalogPostgres();

  @Container static final PostgreSQLContainer CONTAINER = POSTGRES.container();

  @Override
  protected CatalogSyncStore newCatalogSyncStore() {
    String database = POSTGRES.newDatabase();
    POSTGRES.migrate(database);
    return new PostgresCatalogSyncStore(POSTGRES.dataSource(database, CatalogPostgres.ROLE));
  }
}
