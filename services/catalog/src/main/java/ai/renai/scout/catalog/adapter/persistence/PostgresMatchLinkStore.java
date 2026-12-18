// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.persistence;

import ai.renai.scout.catalog.domain.CatalogChanged;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.LinkedEntity;
import ai.renai.scout.catalog.domain.MatchLink;
import ai.renai.scout.catalog.domain.MatchLinkState;
import ai.renai.scout.catalog.domain.MatchLinkStore;
import ai.renai.scout.catalog.domain.Page;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.domain.RawRecordVersion;
import ai.renai.scout.catalog.domain.SourceEdition;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link MatchLinkStore} over the Postgres database of the catalog, whose tables the Flyway
 * migrations in {@code db/migration} create. On the same {@link DataSource} as the {@link
 * PostgresCatalogStore}, a link saved inside its {@code atomically} is kept or dropped with the
 * changes to the catalog. Instants keep the microseconds of {@code timestamptz}.
 */
public final class PostgresMatchLinkStore implements MatchLinkStore {

  private static final String LINKED = "LINKED";
  private static final String CREATED = "CREATED";
  private static final String ID = "id";
  private static final String STATE = "state";
  private static final String HEADER_COLUMNS =
      "id, batch_id, data_provider, match_external_id, competition_external_id,"
          + " season_external_id, lineups_raw_record_id, lineups_version, state, reason, linked_at";
  private static final String IN_FORCE =
      "(select distinct on (data_provider, match_external_id) "
          + HEADER_COLUMNS
          + " from match_links order by data_provider, match_external_id, linked_at desc, id desc)"
          + " in_force";

  private final JdbcClient jdbc;
  private final TransactionTemplate transactions;
  private final TransactionTemplate reading;

  /** Keeps the links in the database {@code dataSource} connects to. */
  public PostgresMatchLinkStore(DataSource dataSource) {
    DataSourceTransactionManager manager = new DataSourceTransactionManager(dataSource);
    this.jdbc = JdbcClient.create(dataSource);
    this.transactions = new TransactionTemplate(manager);
    this.reading = new TransactionTemplate(manager);
    reading.setReadOnly(true);
    reading.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
  }

  @Override
  public void save(MatchLink link) {
    IngestionBatchIngested batch = link.batch();
    transactions.executeWithoutResult(status -> {
      jdbc.sql(
              "insert into match_links ("
                  + HEADER_COLUMNS
                  + ") values (:id, :batch, :dataProvider, :externalId, :competition, :season,"
                  + " :lineups, :lineupsVersion, :state, :reason, :linkedAt) on conflict (id) do"
                  + " update set batch_id = excluded.batch_id, data_provider ="
                  + " excluded.data_provider, match_external_id = excluded.match_external_id,"
                  + " competition_external_id = excluded.competition_external_id,"
                  + " season_external_id = excluded.season_external_id, lineups_raw_record_id ="
                  + " excluded.lineups_raw_record_id, lineups_version = excluded.lineups_version,"
                  + " state = excluded.state, reason = excluded.reason, linked_at ="
                  + " excluded.linked_at")
          .param(ID, link.id())
          .param("batch", batch.batch())
          .param("dataProvider", batch.match().dataProvider())
          .param("externalId", batch.match().id())
          .param("competition", batch.edition().competition().id())
          .param("season", batch.edition().season().id())
          .param("lineups", batch.lineups().id())
          .param("lineupsVersion", new BigDecimal(batch.lineups().version()))
          .param(STATE, link.state().name())
          .param("reason", link.reason())
          .param("linkedAt", link.linkedAt().atOffset(ZoneOffset.UTC))
          .update();
      jdbc.sql("delete from match_link_entities where match_link_id = :id")
          .param(ID, link.id())
          .update();
      List<LinkedEntity> linked = link.linked();
      List<LinkedEntity> created = link.created();
      for (int position = 0; position < linked.size(); position++) {
        insertEntity(link.id(), position, LINKED, linked.get(position));
      }
      for (int position = 0; position < created.size(); position++) {
        insertEntity(link.id(), linked.size() + position, CREATED, created.get(position));
      }
    });
  }

  @Override
  public Optional<MatchLink> current(ExternalReference match) {
    return Optional.ofNullable(
        transactions.execute(status ->
            jdbc.sql(
                    "select "
                        + HEADER_COLUMNS
                        + " from match_links where data_provider = :dataProvider and"
                        + " match_external_id = :externalId order by linked_at desc, id desc"
                        + " limit 1")
                .param("dataProvider", match.dataProvider())
                .param("externalId", match.id())
                .query(PostgresMatchLinkStore::header)
                .optional()
                .map(this::withEntities)
                .orElse(null)));
  }

  @Override
  public Page<MatchLink> current(Optional<MatchLinkState> state, PageRequest page) {
    String filter = state.isPresent() ? " where state = :state" : "";
    Map<String, Object> params = new HashMap<>();
    state.ifPresent(wanted -> params.put(STATE, wanted.name()));
    return Objects.requireNonNull(
        reading.execute(status -> {
          List<MatchLink> items =
              jdbc
                  .sql(
                      "select * from "
                          + IN_FORCE
                          + filter
                          + " order by linked_at desc, id desc limit :limit offset :offset")
                  .params(params)
                  .param("limit", page.limit())
                  .param("offset", page.offset())
                  .query(PostgresMatchLinkStore::header)
                  .list()
                  .stream()
                  .map(this::withEntities)
                  .toList();
          long total =
              jdbc.sql("select count(*) from " + IN_FORCE + filter)
                  .params(params)
                  .query(Long.class)
                  .single();
          return new Page<>(items, page, total);
        }));
  }

  private void insertEntity(UUID link, int position, String outcome, LinkedEntity entity) {
    jdbc.sql(
            "insert into match_link_entities (match_link_id, position, outcome, entity_type,"
                + " entity_id) values (:link, :position, :outcome, :type, :entity)")
        .param("link", link)
        .param("position", position)
        .param("outcome", outcome)
        .param("type", entity.entity().name())
        .param("entity", entity.id())
        .update();
  }

  private static Header header(ResultSet row, int number) throws SQLException {
    String dataProvider = row.getString("data_provider");
    return new Header(
        row.getObject(ID, UUID.class),
        new IngestionBatchIngested(
            row.getObject("batch_id", UUID.class),
            new ExternalReference(dataProvider, row.getString("match_external_id")),
            new SourceEdition(
                new ExternalReference(dataProvider, row.getString("competition_external_id")),
                new ExternalReference(dataProvider, row.getString("season_external_id"))),
            new RawRecordVersion(
                row.getObject("lineups_raw_record_id", UUID.class),
                row.getBigDecimal("lineups_version").toBigIntegerExact())),
        MatchLinkState.valueOf(row.getString(STATE)),
        row.getString("reason"),
        row.getObject("linked_at", OffsetDateTime.class).toInstant());
  }

  private MatchLink withEntities(Header header) {
    List<LinkedEntity> linked = new ArrayList<>();
    List<LinkedEntity> created = new ArrayList<>();
    jdbc.sql(
            "select outcome, entity_type, entity_id from match_link_entities"
                + " where match_link_id = :id order by position")
        .param(ID, header.id())
        .query((row, number) -> {
          LinkedEntity entity =
              new LinkedEntity(
                  CatalogChanged.Entity.valueOf(row.getString("entity_type")),
                  row.getObject("entity_id", UUID.class));
          (LINKED.equals(row.getString("outcome")) ? linked : created).add(entity);
          return entity;
        })
        .list();
    return new MatchLink(
        header.id(),
        header.batch(),
        header.state(),
        header.reason(),
        linked,
        created,
        header.linkedAt());
  }

  private record Header(
      UUID id,
      IngestionBatchIngested batch,
      MatchLinkState state,
      @Nullable String reason,
      Instant linkedAt) {}
}
