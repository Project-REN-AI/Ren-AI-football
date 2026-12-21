// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.CatalogChanged.Entity;
import ai.renai.scout.catalog.domain.CatalogChangedHandler;
import ai.renai.scout.catalog.domain.CatalogSync;
import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.CompetitionOutcome;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.MappedSeason;
import ai.renai.scout.catalog.domain.MatchLink;
import ai.renai.scout.catalog.domain.MatchLinkState;
import ai.renai.scout.catalog.domain.MatchLinking;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.RawRecordVersion;
import ai.renai.scout.catalog.domain.Season;
import ai.renai.scout.catalog.domain.SourceEdition;
import ai.renai.scout.catalog.domain.SyncTrigger;
import ai.renai.scout.catalog.domain.TeamAliases;
import ai.renai.scout.catalog.support.CatalogPostgres;
import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import ai.renai.scout.catalog.support.FakePause;
import ai.renai.scout.catalog.support.FakeRawRecordSource;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Tag("integration")
@Testcontainers
class MatchLinkingPostgresTest {

  private static final CatalogPostgres POSTGRES = new CatalogPostgres();
  private static final ExecutorService THREADS = Executors.newCachedThreadPool();
  private static final String STATSBOMB = "statsbomb";
  private static final String FOOTBALL_DATA = "football-data";
  private static final LocalDate WORLD_CUP_START = LocalDate.parse("2022-11-20");
  private static final LocalDate WORLD_CUP_END = LocalDate.parse("2022-12-18");
  private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");

  @Container static final PostgreSQLContainer CONTAINER = POSTGRES.container();

  @Test
  void linkRacingThePurgeOfItsCompetitionIsCommittedAgainAndFindsItGone() throws Exception {
    String database = POSTGRES.newDatabase();
    POSTGRES.migrate(database);
    DataSource dataSource = POSTGRES.dataSource(database, CatalogPostgres.ROLE);
    PostgresCatalogStore store = new PostgresCatalogStore(dataSource);
    Competition worldCup = new Competition(uuid(1), "FIFA World Cup", "World");
    store.saveCompetition(worldCup, new ExternalReference(FOOTBALL_DATA, "2000"));
    Season season = new Season(uuid(2), worldCup.id(), WORLD_CUP_START, WORLD_CUP_END);
    store.saveSeason(season, new ExternalReference(FOOTBALL_DATA, "1382"));
    FakeClock clock = new FakeClock(NOW);
    FakeCatalogSyncStore syncs = new FakeCatalogSyncStore();
    syncs.save(
        new CatalogSync(
            uuid(3),
            SyncTrigger.MANUAL,
            NOW,
            NOW,
            List.of("WC"),
            List.of(CompetitionOutcome.synced("WC", worldCup.id()))));
    SourceEdition edition =
        new SourceEdition(
            new ExternalReference(STATSBOMB, "43"), new ExternalReference(STATSBOMB, "106"));
    ExternalReference theFinal = new ExternalReference(STATSBOMB, "3869685");
    FakeRawRecordSource source = new FakeRawRecordSource();
    source.keep(
        edition,
        theFinal,
        new RawMatch(
            WORLD_CUP_END,
            Instant.parse("2022-12-18T16:00:00Z"),
            new ProvidedTeam(new ExternalReference(STATSBOMB, "779"), "Argentina"),
            new ProvidedTeam(new ExternalReference(STATSBOMB, "771"), "France"),
            WORLD_CUP_START,
            WORLD_CUP_END,
            List.of(),
            List.of()));
    MatchLinking linking =
        new MatchLinking(
            store,
            syncs,
            new PostgresMatchLinkStore(dataSource),
            source,
            new FakeIdGenerator(),
            clock,
            new CatalogChangedHandler(new FakeCatalogCache(clock)),
            Map.of(edition, new MappedSeason("WC", 2022)),
            TeamAliases.none(),
            new FakePause(clock),
            Duration.ofSeconds(1));
    CountDownLatch deleted = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);

    final CompletableFuture<Boolean> purge =
        CompletableFuture.supplyAsync(
            () ->
                store.atomically(() -> {
                  boolean gone =
                      store.delete(Entity.SEASON, season.id())
                          && store.delete(Entity.COMPETITION, worldCup.id());
                  deleted.countDown();
                  awaitQuietly(release);
                  return gone;
                }),
            THREADS);
    awaitQuietly(deleted);
    CompletableFuture<MatchLink> link =
        CompletableFuture.supplyAsync(
            () ->
                linking.link(
                    new IngestionBatchIngested(
                        uuid(4), theFinal, edition, new RawRecordVersion(uuid(5), BigInteger.ONE))),
            THREADS);
    awaitOneSessionWaitingOnLock(dataSource, database, link);
    release.countDown();
    MatchLink linked = link.get(30, TimeUnit.SECONDS);

    assertThat(
            List.of(
                purge.get(30, TimeUnit.SECONDS),
                linked.state(),
                String.valueOf(linked.reason()).startsWith("competition-not-in-catalog:"),
                clock.now()))
        .containsExactly(true, MatchLinkState.UNLINKED, true, NOW.plusSeconds(1));
  }

  private static void awaitOneSessionWaitingOnLock(
      DataSource dataSource, String database, CompletableFuture<?> unlessDone) {
    JdbcClient sql = JdbcClient.create(dataSource);
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    while (!unlessDone.isDone()
        && sql.sql(
                    "select count(*) from pg_stat_activity"
                        + " where datname = :database and wait_event_type = 'Lock'")
                .param("database", database)
                .query(Long.class)
                .single()
            == 0) {
      assertThat(System.nanoTime()).isLessThan(deadline);
      Thread.onSpinWait();
    }
  }

  private static void awaitQuietly(CountDownLatch latch) {
    try {
      assertThat(latch.await(30, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(interrupted);
    }
  }

  private static UUID uuid(int number) {
    return UUID.fromString("0c000000-0000-7000-8000-%012d".formatted(number));
  }
}
