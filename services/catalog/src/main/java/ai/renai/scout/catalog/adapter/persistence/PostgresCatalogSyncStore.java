// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.persistence;

import ai.renai.scout.catalog.domain.CatalogSync;
import ai.renai.scout.catalog.domain.CatalogSyncStore;
import ai.renai.scout.catalog.domain.CompetitionOutcome;
import ai.renai.scout.catalog.domain.SyncTrigger;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link CatalogSyncStore} over the Postgres database of the catalog, whose tables the Flyway
 * migrations in {@code db/migration} create; it never creates a table itself. Instants keep the
 * microseconds of {@code timestamptz}.
 */
public final class PostgresCatalogSyncStore implements CatalogSyncStore {

  private static final String COMPETITION = "competition";
  private static final String SYNC_COLUMNS =
      "select id, trigger, started_at, finished_at from catalog_syncs";

  private final JdbcClient jdbc;
  private final TransactionTemplate writing;
  private final TransactionTemplate reading;

  /** Keeps the syncs in the database {@code dataSource} connects to. */
  public PostgresCatalogSyncStore(DataSource dataSource) {
    DataSourceTransactionManager transactions = new DataSourceTransactionManager(dataSource);
    this.jdbc = JdbcClient.create(dataSource);
    this.writing = new TransactionTemplate(transactions);
    this.reading = new TransactionTemplate(transactions);
    reading.setReadOnly(true);
    reading.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
  }

  @Override
  public void save(CatalogSync sync) {
    writing.executeWithoutResult(status -> {
      jdbc.sql(
              "insert into catalog_syncs (id, trigger, started_at, finished_at)"
                  + " values (:id, :trigger, :startedAt, :finishedAt) on conflict (id) do update"
                  + " set trigger = excluded.trigger, started_at = excluded.started_at,"
                  + " finished_at = excluded.finished_at")
          .param("id", sync.id())
          .param("trigger", sync.trigger().name())
          .param("startedAt", timestamp(sync.startedAt()))
          .param("finishedAt", timestamp(sync.finishedAt()))
          .update();
      jdbc.sql("delete from catalog_sync_competitions where sync_id = :id")
          .param("id", sync.id())
          .update();
      for (int position = 0; position < sync.competitions().size(); position++) {
        Optional<CompetitionOutcome> outcome =
            position < sync.outcomes().size()
                ? Optional.of(sync.outcomes().get(position))
                : Optional.empty();
        jdbc.sql(
                "insert into catalog_sync_competitions"
                    + " (sync_id, position, competition, status, failure, competition_id)"
                    + " values (:id, :position, :competition, :status, :failure, :competitionId)")
            .param("id", sync.id())
            .param("position", position)
            .param(COMPETITION, sync.competitions().get(position))
            .param("status", outcome.map(o -> o.status().name()).orElse(null))
            .param("failure", outcome.map(CompetitionOutcome::failure).orElse(null))
            .param("competitionId", outcome.map(CompetitionOutcome::competitionId).orElse(null))
            .update();
      }
    });
  }

  @Override
  public Optional<CatalogSync> sync(UUID id) {
    return read(SYNC_COLUMNS + " where id = :id", id);
  }

  @Override
  public Optional<CatalogSync> latest() {
    return read(SYNC_COLUMNS + " order by started_at desc, id desc limit 1", null);
  }

  @Override
  public Optional<Instant> lastSynced(UUID competition) {
    return jdbc.sql(
            "select s.finished_at from catalog_syncs s"
                + " join catalog_sync_competitions c on c.sync_id = s.id"
                + " where c.competition_id = :competition and c.status = 'SYNCED'"
                + " and s.finished_at is not null order by s.finished_at desc limit 1")
        .param(COMPETITION, competition)
        .query(OffsetDateTime.class)
        .optional()
        .map(OffsetDateTime::toInstant);
  }

  @Override
  public Optional<UUID> syncedCompetition(String competition) {
    return jdbc.sql(
            "select c.competition_id from catalog_syncs s"
                + " join catalog_sync_competitions c on c.sync_id = s.id"
                + " where c.competition = :competition and c.status = 'SYNCED'"
                + " and c.competition_id is not null order by s.started_at desc, s.id desc limit 1")
        .param(COMPETITION, competition)
        .query(UUID.class)
        .optional();
  }

  private Optional<CatalogSync> read(String query, @Nullable UUID id) {
    return Optional.ofNullable(
        reading.execute(status -> {
          JdbcClient.StatementSpec statement = jdbc.sql(query);
          if (id != null) {
            statement = statement.param("id", id);
          }
          return statement
              .query(PostgresCatalogSyncStore::syncRow)
              .optional()
              .map(this::withCompetitions)
              .orElse(null);
        }));
  }

  private CatalogSync withCompetitions(SyncRow row) {
    List<String> competitions = new ArrayList<>();
    List<CompetitionOutcome> outcomes = new ArrayList<>();
    jdbc.sql(
            "select competition, status, failure, competition_id from catalog_sync_competitions"
                + " where sync_id = :id order by position")
        .param("id", row.id())
        .query((ResultSet competition) -> {
          String code = competition.getString(COMPETITION);
          competitions.add(code);
          String status = competition.getString("status");
          if (status != null) {
            outcomes.add(
                new CompetitionOutcome(
                    code,
                    CompetitionOutcome.Status.valueOf(status),
                    competition.getString("failure"),
                    competition.getObject("competition_id", UUID.class)));
          }
        });
    return new CatalogSync(
        row.id(), row.trigger(), row.startedAt(), row.finishedAt(), competitions, outcomes);
  }

  private static SyncRow syncRow(ResultSet row, int number) throws SQLException {
    OffsetDateTime finishedAt = row.getObject("finished_at", OffsetDateTime.class);
    return new SyncRow(
        row.getObject("id", UUID.class),
        SyncTrigger.valueOf(row.getString("trigger")),
        row.getObject("started_at", OffsetDateTime.class).toInstant(),
        finishedAt == null ? null : finishedAt.toInstant());
  }

  private static @Nullable OffsetDateTime timestamp(@Nullable Instant instant) {
    return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
  }

  private record SyncRow(
      UUID id, SyncTrigger trigger, Instant startedAt, @Nullable Instant finishedAt) {}
}
