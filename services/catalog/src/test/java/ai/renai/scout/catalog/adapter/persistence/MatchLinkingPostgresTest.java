// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.CatalogChanged.Entity;
import ai.renai.scout.catalog.domain.CatalogChangedHandler;
import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.CatalogSync;
import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.CompetitionOutcome;
import ai.renai.scout.catalog.domain.EntityReference;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.MappedSeason;
import ai.renai.scout.catalog.domain.Match;
import ai.renai.scout.catalog.domain.MatchLink;
import ai.renai.scout.catalog.domain.MatchLinkManagement;
import ai.renai.scout.catalog.domain.MatchLinkState;
import ai.renai.scout.catalog.domain.MatchLinkStore;
import ai.renai.scout.catalog.domain.MatchLinking;
import ai.renai.scout.catalog.domain.MatchReferences;
import ai.renai.scout.catalog.domain.Page;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.domain.Player;
import ai.renai.scout.catalog.domain.ProvidedPlayer;
import ai.renai.scout.catalog.domain.ProvidedSquadMembership;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.RawRecordFailure;
import ai.renai.scout.catalog.domain.RawRecordSource;
import ai.renai.scout.catalog.domain.RawRecordVersion;
import ai.renai.scout.catalog.domain.Season;
import ai.renai.scout.catalog.domain.SourceEdition;
import ai.renai.scout.catalog.domain.SyncTrigger;
import ai.renai.scout.catalog.domain.Team;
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
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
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
  private static final LocalDate FINAL_2018 = LocalDate.parse("2018-07-15");
  private static final SourceEdition EDITION_2022 =
      new SourceEdition(
          new ExternalReference(STATSBOMB, "43"), new ExternalReference(STATSBOMB, "106"));
  private static final SourceEdition EDITION_2018 =
      new SourceEdition(
          new ExternalReference(STATSBOMB, "43"), new ExternalReference(STATSBOMB, "3"));
  private static final ProvidedTeam ARGENTINA =
      new ProvidedTeam(new ExternalReference(STATSBOMB, "779"), "Argentina");
  private static final ProvidedTeam FRANCE =
      new ProvidedTeam(new ExternalReference(STATSBOMB, "771"), "France");
  private static final ProvidedTeam CROATIA =
      new ProvidedTeam(new ExternalReference(STATSBOMB, "785"), "Croatia");
  private static final ProvidedTeam MOROCCO =
      new ProvidedTeam(new ExternalReference(STATSBOMB, "788"), "Morocco");
  private static final ExternalReference MESSI = new ExternalReference(STATSBOMB, "5503");
  private static final ExternalReference DI_MARIA_REFERENCE =
      new ExternalReference(STATSBOMB, "5506");
  private static final String DI_MARIA = "Ángel Di María";
  private static final String FULL_NAME = "Lionel Andrés Messi Cuccittini";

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

  @Test
  void simultaneousLinksOfTheSameMatchesLeaveTheValuesOfTheMostRecentMatchThatGivesEach()
      throws Exception {
    for (int round = 0; round < 3; round++) {
      String database = POSTGRES.newDatabase();
      POSTGRES.migrate(database);
      DataSource dataSource = POSTGRES.dataSource(database, CatalogPostgres.ROLE);
      PostgresCatalogStore store = new PostgresCatalogStore(dataSource);
      Competition worldCup = new Competition(uuid(1), "FIFA World Cup", "World");
      store.saveCompetition(worldCup, new ExternalReference(FOOTBALL_DATA, "2000"));
      Season season2022 = new Season(uuid(2), worldCup.id(), WORLD_CUP_START, WORLD_CUP_END);
      store.saveSeason(season2022, new ExternalReference(STATSBOMB, "43-106"));
      Season season2018 = new Season(uuid(3), worldCup.id(), FINAL_2018, FINAL_2018);
      store.saveSeason(season2018, new ExternalReference(STATSBOMB, "43-3"));
      List<ProvidedTeam> teams = List.of(ARGENTINA, FRANCE, CROATIA, MOROCCO);
      for (int index = 0; index < teams.size(); index++) {
        Team team = Team.named(uuid(10 + index), teams.get(index).name(), NOW);
        store.saveTeam(team, teams.get(index).reference());
        store.addTeamToSeason(season2022.id(), team.id());
        store.addTeamToSeason(season2018.id(), team.id());
      }
      Player messi = new Player(uuid(20), "Messi before the links", null, null);
      store.savePlayer(messi, MESSI);
      store.savePlayer(new Player(uuid(21), DI_MARIA, null, null), DI_MARIA_REFERENCE);
      FakeClock clock = new FakeClock(NOW);
      FakeCatalogSyncStore syncs = new FakeCatalogSyncStore();
      syncs.save(
          new CatalogSync(
              uuid(4),
              SyncTrigger.MANUAL,
              NOW,
              NOW,
              List.of("WC"),
              List.of(CompetitionOutcome.synced("WC", worldCup.id()))));
      FakeRawRecordSource source = new FakeRawRecordSource();
      List<IngestionBatchIngested> batches = keepTheMatchesOfMessi(source);
      MatchLinking linking =
          new MatchLinking(
              store,
              syncs,
              new PostgresMatchLinkStore(dataSource),
              source,
              new FakeIdGenerator(),
              clock,
              new CatalogChangedHandler(new FakeCatalogCache(clock)),
              Map.of(
                  EDITION_2022, new MappedSeason("WC", 2022),
                  EDITION_2018, new MappedSeason("WC", 2018)),
              TeamAliases.none(),
              new FakePause(clock),
              Duration.ofMillis(50));
      CountDownLatch start = new CountDownLatch(1);

      List<CompletableFuture<MatchLink>> links =
          batches.stream()
              .map(batch ->
                  CompletableFuture.supplyAsync(
                      () -> {
                        awaitQuietly(start);
                        return linking.link(batch);
                      },
                      THREADS))
              .toList();
      start.countDown();
      List<MatchLinkState> states = new ArrayList<>();
      for (CompletableFuture<MatchLink> link : links) {
        states.add(link.get(60, TimeUnit.SECONDS).state());
      }

      UUID argentina = store.teamReferencedBy(ARGENTINA.reference()).orElseThrow().id();
      assertThat(
              List.of(
                  states,
                  store.player(messi.id()).orElseThrow(),
                  store.playerSquads(messi.id(), new PageRequest(0, 50)).items().stream()
                      .map(membership ->
                          membership.season().startDate().getYear()
                              + " "
                              + membership.team().equals(argentina)
                              + " "
                              + membership.shirtNumber()
                              + " "
                              + membership.position())
                      .toList()))
          .containsExactly(
              List.of(
                  MatchLinkState.CREATED,
                  MatchLinkState.CREATED,
                  MatchLinkState.CREATED,
                  MatchLinkState.CREATED),
              new Player(messi.id(), FULL_NAME, LocalDate.parse("1987-06-24"), ARGENTINA.name()),
              List.of("2022 true 10 Center Forward", "2018 true 19 Center Attacking Midfield"));
    }
  }

  @Test
  void referencesAreOfOneInstantWhileTheMatchIsLinkedAgainAndItsPlayersArePurged() {
    String database = POSTGRES.newDatabase();
    POSTGRES.migrate(database);
    DataSource dataSource = POSTGRES.dataSource(database, CatalogPostgres.ROLE);
    PostgresCatalogStore store = new PostgresCatalogStore(dataSource);
    PostgresMatchLinkStore links = new PostgresMatchLinkStore(dataSource);
    FakeRawRecordSource source = new FakeRawRecordSource();
    ExternalReference theFinal = new ExternalReference(STATSBOMB, "3869685");
    source.keep(
        EDITION_2022,
        theFinal,
        rawMatch(
            WORLD_CUP_END,
            FRANCE,
            WORLD_CUP_START,
            WORLD_CUP_END,
            squad(new ProvidedPlayer(MESSI, FULL_NAME, null, null), 10, null)));
    Competition worldCup = new Competition(uuid(1), "FIFA World Cup", "World");
    store.saveCompetition(worldCup, new ExternalReference(FOOTBALL_DATA, "2000"));
    MatchLinking linking = linking(store, links, source, worldCup);
    linking.link(batchOf(EDITION_2022, theFinal));
    final Match match = store.matchReferencedBy(theFinal).orElseThrow();
    final UUID messi = store.playerReferencedBy(MESSI).orElseThrow().id();
    final UUID diMaria = store.playerReferencedBy(DI_MARIA_REFERENCE).orElseThrow().id();
    source.clear();
    source.breakDown(new RawRecordFailure("unreachable", "the ingestion did not answer"));
    MatchLinkStore changedOnceRead =
        new ChangedOnceRead(
            links,
            () ->
                CompletableFuture.runAsync(
                        () -> {
                          linking.link(batchOf(EDITION_2022, theFinal));
                          store.unlink(Entity.PLAYER, messi, STATSBOMB);
                        },
                        THREADS)
                    .join());

    MatchReferences references =
        new MatchLinkManagement(store, changedOnceRead, linking).references(match.id(), STATSBOMB);

    assertThat(
            List.of(
                references.players(),
                links.current(theFinal).orElseThrow().state(),
                store.referenceOf(Entity.PLAYER, messi, STATSBOMB)))
        .containsExactly(
            List.of(
                new EntityReference(diMaria, DI_MARIA_REFERENCE),
                new EntityReference(messi, MESSI)),
            MatchLinkState.FAILED,
            Optional.empty());
  }

  private static MatchLinking linking(
      CatalogStore store, MatchLinkStore links, RawRecordSource source, Competition worldCup) {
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
    return new MatchLinking(
        store,
        syncs,
        links,
        source,
        new FakeIdGenerator(),
        clock,
        new CatalogChangedHandler(new FakeCatalogCache(clock)),
        Map.of(EDITION_2022, new MappedSeason("WC", 2022)),
        TeamAliases.none(),
        new FakePause(clock),
        Duration.ofSeconds(1));
  }

  private record ChangedOnceRead(MatchLinkStore links, Runnable change) implements MatchLinkStore {

    @Override
    public void save(MatchLink link) {
      links.save(link);
    }

    @Override
    public Optional<MatchLink> current(ExternalReference match) {
      return links.current(match);
    }

    @Override
    public Page<MatchLink> current(Optional<MatchLinkState> state, PageRequest page) {
      return links.current(state, page);
    }

    @Override
    public Optional<MatchLink> currentOf(UUID match, String dataProvider) {
      Optional<MatchLink> read = links.currentOf(match, dataProvider);
      change.run();
      return read;
    }
  }

  private static List<IngestionBatchIngested> keepTheMatchesOfMessi(FakeRawRecordSource source) {
    LocalDate semiFinalDate = LocalDate.parse("2022-12-13");
    ExternalReference semiFinal = new ExternalReference(STATSBOMB, "3869519");
    ExternalReference sameDay = new ExternalReference(STATSBOMB, "3869520");
    ExternalReference theFinal = new ExternalReference(STATSBOMB, "3869685");
    ExternalReference final2018 = new ExternalReference(STATSBOMB, "8658");
    source.keep(
        EDITION_2022,
        semiFinal,
        rawMatch(
            semiFinalDate,
            CROATIA,
            WORLD_CUP_START,
            WORLD_CUP_END,
            squad(
                new ProvidedPlayer(MESSI, "Leo Messi", LocalDate.parse("1987-06-24"), "Spain"),
                10,
                "Right Wing")));
    source.keep(
        EDITION_2022,
        sameDay,
        rawMatch(
            semiFinalDate,
            MOROCCO,
            WORLD_CUP_START,
            WORLD_CUP_END,
            squad(
                new ProvidedPlayer(MESSI, "Lionel Messi", null, ARGENTINA.name()),
                null,
                "Center Forward")));
    source.keep(
        EDITION_2022,
        theFinal,
        rawMatch(
            WORLD_CUP_END,
            FRANCE,
            WORLD_CUP_START,
            WORLD_CUP_END,
            squad(new ProvidedPlayer(MESSI, FULL_NAME, null, null), null, null)));
    source.keep(
        EDITION_2018,
        final2018,
        rawMatch(
            FINAL_2018,
            FRANCE,
            FINAL_2018,
            FINAL_2018,
            squad(
                new ProvidedPlayer(MESSI, "Messi", LocalDate.parse("1987-06-25"), "Italy"),
                19,
                "Center Attacking Midfield")));
    return List.of(
        batchOf(EDITION_2022, semiFinal),
        batchOf(EDITION_2022, sameDay),
        batchOf(EDITION_2022, theFinal),
        batchOf(EDITION_2018, final2018));
  }

  private static RawMatch rawMatch(
      LocalDate date,
      ProvidedTeam away,
      LocalDate seasonStart,
      LocalDate seasonEnd,
      List<ProvidedSquadMembership> squad) {
    return new RawMatch(
        date,
        date.atTime(19, 0).toInstant(ZoneOffset.UTC),
        ARGENTINA,
        away,
        seasonStart,
        seasonEnd,
        squad,
        List.of());
  }

  private static List<ProvidedSquadMembership> squad(
      ProvidedPlayer messi, @Nullable Integer shirtNumber, @Nullable String position) {
    return List.of(
        new ProvidedSquadMembership(
            new ProvidedPlayer(DI_MARIA_REFERENCE, DI_MARIA, null, null), 11, null),
        new ProvidedSquadMembership(messi, shirtNumber, position));
  }

  private static IngestionBatchIngested batchOf(SourceEdition edition, ExternalReference match) {
    return new IngestionBatchIngested(
        uuid(5), match, edition, new RawRecordVersion(uuid(6), BigInteger.ONE));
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
