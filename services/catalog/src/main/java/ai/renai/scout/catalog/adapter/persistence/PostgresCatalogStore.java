// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.persistence;

import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.Page;
import ai.renai.scout.catalog.domain.PageRequest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link CatalogStore} over the Postgres database of the catalog, whose tables the Flyway
 * migrations in {@code db/migration} create; it never creates a table itself.
 */
public final class PostgresCatalogStore implements CatalogStore {

  private static final String COMPETITION_TYPE = "competition";
  private static final String COMPETITION_COLUMNS =
      "select c.id, c.name, c.area from competitions c";

  private final JdbcClient jdbc;
  private final TransactionTemplate writing;
  private final TransactionTemplate reading;

  /** Keeps the catalog in the database {@code dataSource} connects to. */
  public PostgresCatalogStore(DataSource dataSource) {
    DataSourceTransactionManager transactions = new DataSourceTransactionManager(dataSource);
    this.jdbc = JdbcClient.create(dataSource);
    this.writing = new TransactionTemplate(transactions);
    this.reading = new TransactionTemplate(transactions);
    reading.setReadOnly(true);
    reading.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
  }

  @Override
  public void saveCompetition(Competition competition, ExternalReference reference) {
    writing.executeWithoutResult(status -> {
      jdbc.sql(
              "insert into competitions (id, name, area) values (:id, :name, :area)"
                  + " on conflict (id) do update set name = excluded.name, area = excluded.area")
          .param("id", competition.id())
          .param("name", competition.name())
          .param("area", competition.area())
          .update();
      link(competition.id(), reference);
    });
  }

  private void link(UUID competition, ExternalReference reference) {
    int inserted =
        jdbc.sql(
                "insert into external_references"
                    + " (entity_type, data_provider, external_id, entity_id)"
                    + " values (:type, :dataProvider, :externalId, :entityId) on conflict do nothing")
            .param("type", COMPETITION_TYPE)
            .param("dataProvider", reference.dataProvider())
            .param("externalId", reference.id())
            .param("entityId", competition)
            .update();
    if (inserted == 0 && !referencedEntity(reference).equals(Optional.of(competition))) {
      throw new IllegalStateException(
          "competition "
              + competition
              + " cannot be linked to "
              + reference
              + ": the reference or the data provider is already linked");
    }
  }

  private Optional<UUID> referencedEntity(ExternalReference reference) {
    return jdbc.sql(
            "select entity_id from external_references where entity_type = :type"
                + " and data_provider = :dataProvider and external_id = :externalId")
        .param("type", COMPETITION_TYPE)
        .param("dataProvider", reference.dataProvider())
        .param("externalId", reference.id())
        .query(UUID.class)
        .optional();
  }

  @Override
  public Optional<Competition> competition(UUID id) {
    return jdbc.sql(COMPETITION_COLUMNS + " where c.id = :id")
        .param("id", id)
        .query(PostgresCatalogStore::competitionRow)
        .optional();
  }

  @Override
  public Optional<Competition> competitionReferencedBy(ExternalReference reference) {
    return jdbc.sql(
            COMPETITION_COLUMNS
                + " join external_references r on r.entity_id = c.id and r.entity_type = :type"
                + " where r.data_provider = :dataProvider and r.external_id = :externalId")
        .param("type", COMPETITION_TYPE)
        .param("dataProvider", reference.dataProvider())
        .param("externalId", reference.id())
        .query(PostgresCatalogStore::competitionRow)
        .optional();
  }

  @Override
  public Page<Competition> competitions(PageRequest request) {
    return Objects.requireNonNull(
        reading.execute(status -> {
          List<Competition> items =
              jdbc.sql(
                      COMPETITION_COLUMNS
                          + " order by c.name collate \"C\", c.id limit :limit offset :offset")
                  .param("limit", request.limit())
                  .param("offset", request.offset())
                  .query(PostgresCatalogStore::competitionRow)
                  .list();
          long total = jdbc.sql("select count(*) from competitions").query(Long.class).single();
          return new Page<>(items, request.offset(), request.limit(), total);
        }));
  }

  private static Competition competitionRow(ResultSet row, int number) throws SQLException {
    return new Competition(
        row.getObject("id", UUID.class), row.getString("name"), row.getString("area"));
  }
}
