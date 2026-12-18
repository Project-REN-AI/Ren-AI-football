// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.support.CatalogPostgres;
import ai.renai.scout.catalog.support.CatalogStoreContract;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Tag("integration")
@Testcontainers
class PostgresCatalogStoreTest extends CatalogStoreContract {

  private static final CatalogPostgres POSTGRES = new CatalogPostgres();

  @Container static final PostgreSQLContainer CONTAINER = POSTGRES.container();

  @Override
  protected CatalogStore newCatalogStore() {
    String database = POSTGRES.newDatabase();
    POSTGRES.migrate(database);
    return new PostgresCatalogStore(POSTGRES.dataSource(database, CatalogPostgres.ROLE));
  }

  @Test
  void initScriptCreatesTheCatalogDatabaseOwnedByTheCatalogRole() {
    POSTGRES.migrate(CatalogPostgres.ROLE);

    assertThat(
            JdbcClient.create(POSTGRES.dataSource(CatalogPostgres.ROLE, CatalogPostgres.ROLE))
                .sql(
                    "select tablename from pg_tables where tableowner = 'catalog'"
                        + " and tablename <> 'flyway_schema_history' order by tablename")
                .query(String.class)
                .list())
        .isEqualTo(
            List.of(
                "catalog_sync_competitions",
                "catalog_syncs",
                "competitions",
                "external_references",
                "match_link_entities",
                "match_links",
                "matches",
                "players",
                "season_teams",
                "seasons",
                "squad_memberships",
                "team_names",
                "teams"));
  }

  @Test
  void createsNoTableItself() {
    String unmigrated = POSTGRES.newDatabase();
    CatalogStore store =
        new PostgresCatalogStore(POSTGRES.dataSource(unmigrated, CatalogPostgres.ROLE));

    assertThatThrownBy(() -> store.competitions(new PageRequest(0, 50)))
        .isInstanceOf(BadSqlGrammarException.class)
        .rootCause()
        .hasMessageContaining("relation \"competitions\" does not exist");
  }
}
