// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import ai.renai.scout.catalog.domain.CatalogChanged.Entity;
import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.DatedMatch;
import ai.renai.scout.catalog.domain.EntityReference;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.LinkedEntity;
import ai.renai.scout.catalog.domain.LinkedTeams;
import ai.renai.scout.catalog.domain.Match;
import ai.renai.scout.catalog.domain.MatchLink;
import ai.renai.scout.catalog.domain.MatchLinkState;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.domain.Player;
import ai.renai.scout.catalog.domain.RawRecordVersion;
import ai.renai.scout.catalog.domain.Season;
import ai.renai.scout.catalog.domain.SourceEdition;
import ai.renai.scout.catalog.domain.SquadMembership;
import ai.renai.scout.catalog.domain.Team;
import ai.renai.scout.catalog.support.CatalogPostgres;
import ai.renai.scout.catalog.support.CatalogStoreContract;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Tag("integration")
@Testcontainers
class PostgresCatalogStoreTest extends CatalogStoreContract {

  private static final String LIONEL_MESSI = "Lionel Messi";
  private static final String MESSI_BIRTH_DATE = "1987-06-24";
  private static final String SEMI_FINAL = "3869519";
  private static final String CROATIA_NAME = "Croatia";
  private static final String OPENING_DATE = "2022-11-20";
  private static final String WORLD = "World";
  private static final String WORLD_CUP_NAME = "FIFA World Cup";
  private static final String ARGENTINA_NAME = "Argentina";
  private static final String FINAL_DATE = "2022-12-18";
  private static final CatalogPostgres POSTGRES = new CatalogPostgres();
  private static final String WORLD_CUP_2022 = "106";
  private static final String ARGENTINA = "779";
  private static final String MESSI = "5503";
  private static final String KEPT = "kept";
  private static final Instant KICK_OFF = Instant.parse("2022-12-18T15:00:00Z");
  private static final ExecutorService THREADS = Executors.newCachedThreadPool();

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
                "squad_membership_matches",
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

  @Test
  void migrationKeepsEachSquadMembershipThatTheLinkInForceOfMatchBroughtWithThatMatch() {
    String database = POSTGRES.newDatabase();
    POSTGRES.migrate(database, "8");
    CatalogStore store =
        new PostgresCatalogStore(POSTGRES.dataSource(database, CatalogPostgres.ROLE));
    Competition worldCup = new Competition(uuid(1), WORLD_CUP_NAME, WORLD);
    store.saveCompetition(worldCup, statsBomb("43"));
    Season season =
        new Season(
            uuid(2), worldCup.id(), LocalDate.parse(OPENING_DATE), LocalDate.parse(FINAL_DATE));
    store.saveSeason(season, statsBomb(WORLD_CUP_2022));
    Team argentina = Team.named(uuid(3), ARGENTINA_NAME, KICK_OFF);
    Team france = Team.named(uuid(4), "France", KICK_OFF);
    Team croatia = Team.named(uuid(5), CROATIA_NAME, KICK_OFF);
    for (Team team : List.of(argentina, france, croatia)) {
      store.saveTeam(team, statsBomb(team.currentName().name()));
      store.addTeamToSeason(season.id(), team.id());
    }
    ExternalReference finalReference = statsBomb("3869685");
    ExternalReference semiFinalReference = statsBomb(SEMI_FINAL);
    Match theFinal = match(uuid(6), season, argentina, france);
    Match semiFinal = match(uuid(7), season, argentina, croatia);
    store.saveMatch(theFinal, finalReference);
    store.saveMatch(semiFinal, semiFinalReference);
    Player messi = new Player(uuid(8), LIONEL_MESSI, null, null);
    Player mbappe = new Player(uuid(9), "Kylian Mbappé", null, null);
    Player modric = new Player(uuid(10), "Luka Modrić", null, null);
    SquadMembership messiInArgentina =
        new SquadMembership(messi, argentina.id(), season.id(), 10, null);
    SquadMembership mbappeInFrance =
        new SquadMembership(mbappe, france.id(), season.id(), 10, null);
    for (Player player : List.of(messi, mbappe, modric)) {
      savePlayerBeforeTheMigration(database, player, statsBomb(player.name()));
    }
    store.saveSquadMembership(messiInArgentina);
    store.saveSquadMembership(mbappeInFrance);
    store.saveSquadMembership(new SquadMembership(modric, croatia.id(), season.id(), 10, null));
    saveLinkBeforeTheMigration(
        database,
        link(uuid(11), finalReference, MatchLinkState.LINKED, theFinal.id(), messi, mbappe));
    saveLinkBeforeTheMigration(
        database,
        link(uuid(12), semiFinalReference, MatchLinkState.LINKED, semiFinal.id(), modric));
    saveLinkBeforeTheMigration(
        database,
        new MatchLink(
            uuid(13),
            batchOf(semiFinalReference),
            MatchLinkState.UNLINKED,
            "edition-not-mapped: the configuration maps no season to the edition",
            null,
            List.of(),
            List.of(),
            KICK_OFF.plusSeconds(60)));

    POSTGRES.migrate(database);

    List<SquadMembership> takenOutWithMbappe =
        store.replaceMatchSquads(dated(finalReference), List.of(messiInArgentina));
    assertThat(
            List.of(
                takenOutWithMbappe,
                store.squad(argentina.id(), season.id(), new PageRequest(0, 50)).items(),
                store.squad(croatia.id(), season.id(), new PageRequest(0, 50)).total(),
                store.player(modric.id()).isPresent()))
        .containsExactly(List.of(mbappeInFrance), List.of(messiInArgentina), 0L, true);
  }

  @Test
  void migrationCreditsTheMatchBetweenBothTeamsOfThePlayerWithBothUntilItIsLinkedAgain() {
    String database = POSTGRES.newDatabase();
    POSTGRES.migrate(database, "8");
    CatalogStore store =
        new PostgresCatalogStore(POSTGRES.dataSource(database, CatalogPostgres.ROLE));
    Competition league = new Competition(uuid(1), "Premier League", "England");
    store.saveCompetition(league, statsBomb("2"));
    Season season =
        new Season(
            uuid(2), league.id(), LocalDate.parse("2022-08-05"), LocalDate.parse("2023-05-28"));
    store.saveSeason(season, statsBomb("235"));
    Team arsenal = Team.named(uuid(3), "Arsenal", KICK_OFF);
    Team chelsea = Team.named(uuid(4), "Chelsea", KICK_OFF);
    Team fulham = Team.named(uuid(5), "Fulham", KICK_OFF);
    for (Team team : List.of(arsenal, chelsea, fulham)) {
      store.saveTeam(team, statsBomb(team.currentName().name()));
      store.addTeamToSeason(season.id(), team.id());
    }
    ExternalReference arsenalFulham = statsBomb("3837301");
    ExternalReference arsenalChelsea = statsBomb("3837302");
    Match againstFulham = match(uuid(6), season, arsenal, fulham);
    Match againstChelsea = match(uuid(7), season, arsenal, chelsea);
    store.saveMatch(againstFulham, arsenalFulham);
    store.saveMatch(againstChelsea, arsenalChelsea);
    Player jorginho = new Player(uuid(8), "Jorginho", null, null);
    savePlayerBeforeTheMigration(database, jorginho, statsBomb("3961"));
    SquadMembership atArsenal = new SquadMembership(jorginho, arsenal.id(), season.id(), 20, null);
    SquadMembership atChelsea = new SquadMembership(jorginho, chelsea.id(), season.id(), 5, null);
    store.saveSquadMembership(atArsenal);
    store.saveSquadMembership(atChelsea);
    saveLinkBeforeTheMigration(
        database,
        link(uuid(11), arsenalFulham, MatchLinkState.LINKED, againstFulham.id(), jorginho));
    saveLinkBeforeTheMigration(
        database,
        link(uuid(12), arsenalChelsea, MatchLinkState.LINKED, againstChelsea.id(), jorginho));
    POSTGRES.migrate(database);
    List<Object> migrated =
        List.of(
            store.squad(arsenal.id(), season.id(), new PageRequest(0, 50)).items(),
            store.squad(chelsea.id(), season.id(), new PageRequest(0, 50)).items());

    List<SquadMembership> keptByTheAmbiguousMatch = store.removeMatchSquads(arsenalFulham);
    List<SquadMembership> removedOnceLinkedAgain =
        store.replaceMatchSquads(dated(arsenalChelsea), List.of(atChelsea));

    assertThat(
            List.of(
                migrated,
                keptByTheAmbiguousMatch,
                removedOnceLinkedAgain,
                store.squad(arsenal.id(), season.id(), new PageRequest(0, 50)).total(),
                store.squad(chelsea.id(), season.id(), new PageRequest(0, 50)).items()))
        .containsExactly(
            List.of(List.of(atArsenal), List.of(atChelsea)),
            List.of(atArsenal),
            List.of(atArsenal),
            0L,
            List.of(atChelsea));
  }

  @Test
  void migrationKeepsTheTeamsOfEachLinkAndFailsTheOneWhoseTeamHasNoIdOfTheDataProvider() {
    String database = POSTGRES.newDatabase();
    POSTGRES.migrate(database, "10");
    CatalogStore store =
        new PostgresCatalogStore(POSTGRES.dataSource(database, CatalogPostgres.ROLE));
    Competition worldCup = new Competition(uuid(1), WORLD_CUP_NAME, WORLD);
    store.saveCompetition(worldCup, statsBomb("43"));
    Season season =
        new Season(
            uuid(2), worldCup.id(), LocalDate.parse(OPENING_DATE), LocalDate.parse(FINAL_DATE));
    store.saveSeason(season, statsBomb(WORLD_CUP_2022));
    Team argentina = Team.named(uuid(3), ARGENTINA_NAME, KICK_OFF);
    Team france = Team.named(uuid(4), "France", KICK_OFF);
    Team croatia = Team.named(uuid(5), CROATIA_NAME, KICK_OFF);
    store.saveTeam(argentina, statsBomb(ARGENTINA));
    store.saveTeam(france, statsBomb("771"));
    store.saveTeam(croatia, new ExternalReference("football-data", "799"));
    ExternalReference finalReference = statsBomb("3869685");
    ExternalReference semiFinalReference = statsBomb(SEMI_FINAL);
    Match theFinal = match(uuid(6), season, argentina, france);
    Match semiFinal = match(uuid(7), season, argentina, croatia);
    store.saveMatch(theFinal, finalReference);
    store.saveMatch(semiFinal, semiFinalReference);
    saveLinkBeforeTheMigration(
        database, link(uuid(11), finalReference, MatchLinkState.LINKED, theFinal.id()));
    saveLinkBeforeTheMigration(
        database, link(uuid(12), semiFinalReference, MatchLinkState.CREATED, semiFinal.id()));

    POSTGRES.migrate(database);

    PostgresMatchLinkStore links =
        new PostgresMatchLinkStore(POSTGRES.dataSource(database, CatalogPostgres.ROLE));
    MatchLink ofTheFinal = links.current(finalReference).orElseThrow();
    MatchLink ofTheSemiFinal = links.current(semiFinalReference).orElseThrow();
    assertThat(
            List.of(
                ofTheFinal.state(),
                Optional.ofNullable(ofTheFinal.teams()),
                ofTheSemiFinal.state(),
                Optional.ofNullable(ofTheSemiFinal.teams()),
                String.valueOf(ofTheSemiFinal.reason()).startsWith("teams-not-kept: ")))
        .containsExactly(
            MatchLinkState.LINKED,
            Optional.of(
                new LinkedTeams(
                    new EntityReference(argentina.id(), statsBomb(ARGENTINA)),
                    new EntityReference(france.id(), statsBomb("771")))),
            MatchLinkState.FAILED,
            Optional.empty(),
            true);
  }

  @Test
  void migrationTakesOutWhatTheLinkItFailsBroughtAsRemovingItsSquadsDoes() {
    String database = POSTGRES.newDatabase();
    POSTGRES.migrate(database, "10");
    CatalogStore store =
        new PostgresCatalogStore(POSTGRES.dataSource(database, CatalogPostgres.ROLE));
    Competition worldCup = new Competition(uuid(1), WORLD_CUP_NAME, WORLD);
    store.saveCompetition(worldCup, statsBomb("43"));
    Season season =
        new Season(
            uuid(2), worldCup.id(), LocalDate.parse(OPENING_DATE), LocalDate.parse(FINAL_DATE));
    store.saveSeason(season, statsBomb(WORLD_CUP_2022));
    Team argentina = Team.named(uuid(3), ARGENTINA_NAME, KICK_OFF);
    Team croatia = Team.named(uuid(5), CROATIA_NAME, KICK_OFF);
    store.saveTeam(argentina, statsBomb(ARGENTINA));
    store.saveTeam(croatia, new ExternalReference("football-data", "799"));
    ExternalReference semiFinalReference = statsBomb(SEMI_FINAL);
    Match semiFinal = match(uuid(7), season, argentina, croatia);
    store.saveMatch(semiFinal, semiFinalReference);
    Player messi = new Player(uuid(8), LIONEL_MESSI, null, null);
    Player modric = new Player(uuid(9), "Luka Modrić", null, null);
    store.savePlayer(messi, statsBomb(MESSI));
    store.savePlayer(modric, statsBomb("5463"));
    SquadMembership inTheOpening =
        new SquadMembership(messi, argentina.id(), season.id(), 10, "Right Wing");
    store.replaceMatchSquads(
        new DatedMatch(statsBomb("3857300"), LocalDate.parse("2022-11-22")), List.of(inTheOpening));
    store.replaceMatchSquads(
        new DatedMatch(semiFinalReference, LocalDate.parse("2022-12-13")),
        List.of(
            new SquadMembership(
                new Player(messi.id(), "Leo Messi", LocalDate.parse(MESSI_BIRTH_DATE), null),
                argentina.id(),
                season.id(),
                19,
                null),
            new SquadMembership(modric, croatia.id(), season.id(), 10, null)));
    saveLinkBeforeTheMigration(
        database,
        link(uuid(12), semiFinalReference, MatchLinkState.LINKED, semiFinal.id(), messi, modric));

    POSTGRES.migrate(database);

    MatchLink failed =
        new PostgresMatchLinkStore(POSTGRES.dataSource(database, CatalogPostgres.ROLE))
            .current(semiFinalReference)
            .orElseThrow();
    Player messiOfTheOpening =
        new Player(messi.id(), LIONEL_MESSI, LocalDate.parse(MESSI_BIRTH_DATE), null);
    assertThat(
            List.of(
                failed.state(),
                failed.linked(),
                store.squadMembershipsOf(messi.id()),
                store.squadMembershipsOf(modric.id()),
                store.player(modric.id())))
        .containsExactly(
            MatchLinkState.FAILED,
            List.of(),
            List.of(
                new SquadMembership(
                    messiOfTheOpening, argentina.id(), season.id(), 10, "Right Wing")),
            List.of(),
            Optional.of(modric));
  }

  @Test
  void migrationCountsWhatTheCatalogKnewAsGivenByTheMostRecentMatchThatBroughtIt() {
    String database = POSTGRES.newDatabase();
    POSTGRES.migrate(database, "8");
    CatalogStore store =
        new PostgresCatalogStore(POSTGRES.dataSource(database, CatalogPostgres.ROLE));
    Competition worldCup = new Competition(uuid(1), WORLD_CUP_NAME, WORLD);
    store.saveCompetition(worldCup, statsBomb("43"));
    Season season =
        new Season(
            uuid(2), worldCup.id(), LocalDate.parse(OPENING_DATE), LocalDate.parse(FINAL_DATE));
    store.saveSeason(season, statsBomb(WORLD_CUP_2022));
    Team argentina = Team.named(uuid(3), ARGENTINA_NAME, KICK_OFF);
    Team croatia = Team.named(uuid(4), CROATIA_NAME, KICK_OFF);
    for (Team team : List.of(argentina, croatia)) {
      store.saveTeam(team, statsBomb(team.currentName().name()));
      store.addTeamToSeason(season.id(), team.id());
    }
    ExternalReference semiFinal = statsBomb(SEMI_FINAL);
    Match semiFinalMatch =
        new Match(
            uuid(5),
            season.id(),
            argentina.id(),
            croatia.id(),
            Instant.parse("2022-12-13T19:00:00Z"),
            MatchStatus.FINISHED,
            null);
    store.saveMatch(semiFinalMatch, semiFinal);
    Player messi = new Player(uuid(6), LIONEL_MESSI, LocalDate.parse(MESSI_BIRTH_DATE), null);
    savePlayerBeforeTheMigration(database, messi, statsBomb(MESSI));
    store.saveSquadMembership(new SquadMembership(messi, argentina.id(), season.id(), 10, null));
    saveLinkBeforeTheMigration(
        database, link(uuid(7), semiFinal, MatchLinkState.LINKED, semiFinalMatch.id(), messi));
    POSTGRES.migrate(database);
    DatedMatch groupMatch = new DatedMatch(statsBomb("3857300"), LocalDate.parse("2022-11-22"));

    store.replaceMatchSquads(
        groupMatch,
        List.of(
            new SquadMembership(
                new Player(messi.id(), "Leo Messi", LocalDate.parse("1987-06-25"), ARGENTINA_NAME),
                argentina.id(),
                season.id(),
                19,
                "Right Wing")));
    Player afterTheOlderMatch = store.player(messi.id()).orElseThrow();
    store.replaceMatchSquads(
        new DatedMatch(statsBomb("3869685"), LocalDate.parse(FINAL_DATE)),
        List.of(
            new SquadMembership(
                new Player(messi.id(), "Lionel Andrés Messi", null, null),
                argentina.id(),
                season.id(),
                null,
                null)));

    assertThat(
            List.of(
                afterTheOlderMatch,
                store.player(messi.id()).orElseThrow(),
                store.squad(argentina.id(), season.id(), new PageRequest(0, 50)).items().stream()
                    .map(membership -> membership.shirtNumber() + " " + membership.position())
                    .toList()))
        .containsExactly(
            new Player(messi.id(), LIONEL_MESSI, LocalDate.parse(MESSI_BIRTH_DATE), ARGENTINA_NAME),
            new Player(
                messi.id(),
                "Lionel Andrés Messi",
                LocalDate.parse(MESSI_BIRTH_DATE),
                ARGENTINA_NAME),
            List.of("10 Right Wing"));
  }

  @Test
  void linkThatTakesOutThePlayerWaitsForTheLinkThatBringsHimAndKeepsHim() throws Exception {
    Concurrent squads = concurrentSquads();
    squads.store().replaceMatchSquads(dated(statsBomb("m1")), List.of(squads.member()));

    List<Object> outcome =
        squads.whileHolding(
            () ->
                squads.store().replaceMatchSquads(dated(statsBomb("m2")), List.of(squads.member())),
            () -> squads.store().removeMatchSquads(statsBomb("m1")));

    assertThat(outcome)
        .containsExactly(List.of(), List.of(squads.member()), List.of(squads.member()));
  }

  @Test
  void linkThatBringsThePlayerWaitsForTheLinkThatTakesHimOutAndKeepsHim() throws Exception {
    Concurrent squads = concurrentSquads();
    squads.store().replaceMatchSquads(dated(statsBomb("m1")), List.of(squads.member()));

    List<Object> outcome =
        squads.whileHolding(
            () -> squads.store().removeMatchSquads(statsBomb("m1")),
            () ->
                squads
                    .store()
                    .replaceMatchSquads(dated(statsBomb("m2")), List.of(squads.member())));

    assertThat(outcome)
        .containsExactly(List.of(squads.member()), List.of(), List.of(squads.member()));
  }

  @Test
  void deletingThePlayerWaitsForTheLinkThatBringsHimAndRemovesWhatItBrought() throws Exception {
    Concurrent squads = concurrentSquads();
    squads.store().replaceMatchSquads(dated(statsBomb("m1")), List.of(squads.member()));

    assertThat(deletingThePlayerWhileLinking(squads)).containsExactly(List.of(), true, List.of());
  }

  @Test
  void deletingThePlayerWaitsForTheLinkThatBringsHimToTheSquadFirstAndRemovesIt() throws Exception {
    Concurrent squads = concurrentSquads();

    assertThat(deletingThePlayerWhileLinking(squads)).containsExactly(List.of(), true, List.of());
  }

  private static List<Object> deletingThePlayerWhileLinking(Concurrent squads) throws Exception {
    return squads.whileHolding(
        () -> squads.store().replaceMatchSquads(dated(statsBomb("m2")), List.of(squads.member())),
        () -> squads.store().delete(Entity.PLAYER, squads.member().player().id()));
  }

  @Test
  void relinkingTheSameMatchAtOnceKeepsWhatTheLinkCommittedLastBrings() throws Exception {
    Concurrent squads = concurrentSquads();

    List<Object> outcome =
        squads.whileHolding(
            () ->
                squads.store().replaceMatchSquads(dated(statsBomb("m1")), List.of(squads.member())),
            () -> squads.store().removeMatchSquads(statsBomb("m1")));

    assertThat(outcome).containsExactly(List.of(), List.of(squads.member()), List.of());
  }

  @Test
  void concurrentLinksOfOverlappingSquadsAllCommitWithTheUnionOfWhatTheyBring() throws Exception {
    Concurrent squads = concurrentSquads();
    CatalogStore store = squads.store();
    List<SquadMembership> squad = new ArrayList<>();
    for (int number = 0; number < 3; number++) {
      Player player = new Player(uuid(20 + number), "Player " + number, null, null);
      store.savePlayer(player, statsBomb("p" + number));
      squad.add(
          new SquadMembership(
              player, squads.member().team(), squads.member().season(), number + 1, null));
    }
    store.replaceMatchSquads(dated(statsBomb("m9")), List.of(squad.get(2)));

    List<Object> outcome =
        squads.whileHolding(
            () -> store.replaceMatchSquads(dated(statsBomb("mW")), List.of(squad.get(0))),
            () -> store.replaceMatchSquads(dated(statsBomb("mX")), squad),
            () -> {
              store.replaceMatchSquads(dated(statsBomb("mZ")), List.of(squad.get(1)));
              return async(() ->
                  store.replaceMatchSquads(
                      dated(statsBomb("mY")), List.of(squad.get(1), squad.get(2))));
            });

    assertThat(outcome).containsExactly(List.of(), List.of(), List.of(), squad);
  }

  @Test
  void deletingThePlayerAndRelinkingHisMatchWhileAnotherLinkHoldsHimAllCommit() throws Exception {
    Concurrent squads = concurrentSquads();
    CatalogStore store = squads.store();
    store.replaceMatchSquads(dated(statsBomb("m1")), List.of(squads.member()));

    List<Object> outcome =
        squads.whileHolding(
            () -> store.replaceMatchSquads(dated(statsBomb("m2")), List.of(squads.member())),
            () -> store.delete(Entity.PLAYER, squads.member().player().id()),
            () -> async(() -> store.removeMatchSquads(statsBomb("m1"))));

    assertThat(outcome).containsExactly(List.of(), true, List.of(), List.of());
  }

  @Test
  void deletingThePlayerWaitsForTheLinkThatSavedHimAndBringsHimToTheSquad() throws Exception {
    Concurrent squads = concurrentSquads();
    Player player = squads.member().player();

    assertThat(
            deletingWhileLinking(
                squads,
                () -> squads.store().savePlayer(player, statsBomb(MESSI)),
                Entity.PLAYER,
                player.id()))
        .containsExactly(List.of(), true, List.of());
  }

  @Test
  void deletingTheTeamWaitsForTheLinkThatSavedItAndBringsThePlayerToItsSquad() throws Exception {
    Concurrent squads = concurrentSquads();
    UUID team = squads.member().team();

    assertThat(
            deletingWhileLinking(
                squads,
                () -> {
                  squads
                      .store()
                      .saveTeam(squads.store().team(team).orElseThrow(), statsBomb(ARGENTINA));
                  squads.store().addTeamToSeason(squads.member().season(), team);
                },
                Entity.TEAM,
                team))
        .containsExactly(List.of(), true, List.of());
  }

  @Test
  void deletingTheSeasonWaitsForTheLinkThatSavedItAndBringsThePlayerToItsSquad() throws Exception {
    Concurrent squads = concurrentSquads();
    UUID season = squads.member().season();

    assertThat(
            deletingWhileLinking(
                squads,
                () ->
                    squads
                        .store()
                        .saveSeason(
                            squads.store().season(season).orElseThrow(), statsBomb(WORLD_CUP_2022)),
                Entity.SEASON,
                season))
        .containsExactly(List.of(), true, List.of());
  }

  private static List<Object> deletingWhileLinking(
      Concurrent squads, Runnable linkSaves, Entity entity, UUID id) throws Exception {
    CatalogStore store = squads.store();
    store.replaceMatchSquads(dated(statsBomb("m1")), List.of(squads.member()));
    CountDownLatch saved = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    final CompletableFuture<List<SquadMembership>> link =
        async(() ->
            store.atomically(() -> {
              linkSaves.run();
              saved.countDown();
              Concurrent.awaitQuietly(release);
              return store.replaceMatchSquads(dated(statsBomb("m2")), List.of(squads.member()));
            }));
    assertThat(saved.await(30, TimeUnit.SECONDS)).isTrue();
    CompletableFuture<Boolean> deleted = async(() -> store.delete(entity, id));
    squads.awaitSessionsWaitingOnLock(1, deleted);
    release.countDown();
    return List.of(
        link.get(30, TimeUnit.SECONDS),
        deleted.get(30, TimeUnit.SECONDS),
        store.squadMembershipsOf(squads.member().player().id()));
  }

  @Test
  void atomicallyThrowsTheConflictAndKeepsNothingWhenPostgresGivesUpTheChanges() throws Exception {
    Concurrent squads = concurrentSquads();
    CatalogStore store = squads.store();
    Player messi = squads.member().player();
    Player dybala = new Player(uuid(9), "Paulo Dybala", null, null);
    store.savePlayer(dybala, statsBomb("8221"));
    Player renamedMessi = new Player(messi.id(), "Leo Messi", null, null);
    Player renamedDybala = new Player(dybala.id(), "La Joya", null, null);
    CountDownLatch bothSavedOne = new CountDownLatch(2);

    final CompletableFuture<Object> first =
        async(() ->
            store.atomically(() -> {
              store.savePlayer(renamedMessi, statsBomb(MESSI));
              bothSavedOne.countDown();
              Concurrent.awaitQuietly(bothSavedOne);
              store.savePlayer(renamedDybala, statsBomb("8221"));
              return KEPT;
            }));
    CompletableFuture<Object> second =
        async(() ->
            store.atomically(() -> {
              store.savePlayer(dybala, statsBomb("8221"));
              bothSavedOne.countDown();
              Concurrent.awaitQuietly(bothSavedOne);
              store.savePlayer(messi, statsBomb(MESSI));
              return KEPT;
            }));
    List<String> outcomes = List.of(outcomeOf(first), outcomeOf(second));

    assertThat(
            List.of(
                outcomes.stream().sorted().toList(),
                store.player(messi.id()).orElseThrow().name()
                    + " "
                    + store.player(dybala.id()).orElseThrow().name()))
        .isIn(
            List.of(List.of("CatalogWriteConflict", KEPT), "Leo Messi La Joya"),
            List.of(List.of("CatalogWriteConflict", KEPT), "Lionel Messi Paulo Dybala"));
  }

  private static String outcomeOf(CompletableFuture<Object> transaction) throws Exception {
    try {
      transaction.get(30, TimeUnit.SECONDS);
      return KEPT;
    } catch (ExecutionException failed) {
      return Objects.requireNonNull(failed.getCause()).getClass().getSimpleName();
    }
  }

  @Test
  void atomicallyLetsEveryViolationButOfForeignKeysThrough() {
    String database = POSTGRES.newDatabase();
    POSTGRES.migrate(database);
    DataSource dataSource = POSTGRES.dataSource(database, CatalogPostgres.ROLE);
    CatalogStore store = new PostgresCatalogStore(dataSource);
    JdbcClient sql = JdbcClient.create(dataSource);

    Throwable thrown =
        catchThrowable(() ->
            store.atomically(() -> {
              for (int copy = 0; copy < 2; copy++) {
                sql.sql("insert into competitions (id, name, area) values (:id, 'Liga', 'Spain')")
                    .param("id", uuid(1))
                    .update();
              }
              return KEPT;
            }));

    assertThat(List.of(thrown.getClass(), store.competitions(new PageRequest(0, 10)).total()))
        .containsExactly(DuplicateKeyException.class, 0L);
  }

  private static Concurrent concurrentSquads() {
    String database = POSTGRES.newDatabase();
    POSTGRES.migrate(database);
    CatalogStore store =
        new PostgresCatalogStore(POSTGRES.dataSource(database, CatalogPostgres.ROLE));
    Competition worldCup = new Competition(uuid(1), WORLD_CUP_NAME, WORLD);
    store.saveCompetition(worldCup, statsBomb("43"));
    Season season =
        new Season(
            uuid(2), worldCup.id(), LocalDate.parse(OPENING_DATE), LocalDate.parse(FINAL_DATE));
    store.saveSeason(season, statsBomb(WORLD_CUP_2022));
    Team argentina = Team.named(uuid(3), ARGENTINA_NAME, KICK_OFF);
    store.saveTeam(argentina, statsBomb(ARGENTINA));
    store.addTeamToSeason(season.id(), argentina.id());
    Player messi = new Player(uuid(8), LIONEL_MESSI, null, null);
    store.savePlayer(messi, statsBomb(MESSI));
    return new Concurrent(
        database, store, new SquadMembership(messi, argentina.id(), season.id(), 10, null));
  }

  private record Concurrent(String database, CatalogStore store, SquadMembership member) {

    List<Object> whileHolding(Supplier<?> holding, Supplier<?> waiting) throws Exception {
      List<Object> outcome =
          new ArrayList<>(
              whileHolding(holding, waiting, () -> CompletableFuture.completedFuture(List.of())));
      outcome.remove(2);
      return outcome;
    }

    List<Object> whileHolding(
        Supplier<?> holding, Supplier<?> waiting, Supplier<CompletableFuture<?>> meanwhile)
        throws Exception {
      CountDownLatch held = new CountDownLatch(1);
      CountDownLatch release = new CountDownLatch(1);
      final CompletableFuture<Object> first =
          async(() ->
              store.atomically(() -> {
                Object result = holding.get();
                held.countDown();
                awaitQuietly(release);
                return result;
              }));
      assertThat(held.await(30, TimeUnit.SECONDS)).isTrue();
      CompletableFuture<Object> second = async(waiting::get);
      awaitSessionsWaitingOnLock(1, second);
      CompletableFuture<?> third = meanwhile.get();
      awaitSessionsWaitingOnLock(2, third);
      release.countDown();
      List<Object> outcome = new ArrayList<>();
      outcome.add(first.get(30, TimeUnit.SECONDS));
      outcome.add(second.get(30, TimeUnit.SECONDS));
      outcome.add(third.get(30, TimeUnit.SECONDS));
      outcome.add(store.squad(member.team(), member.season(), new PageRequest(0, 50)).items());
      return outcome;
    }

    private void awaitSessionsWaitingOnLock(long sessions, CompletableFuture<?> unlessDone) {
      JdbcClient sql = JdbcClient.create(POSTGRES.dataSource(database, CatalogPostgres.ROLE));
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
      while (!unlessDone.isDone()
          && sql.sql(
                      "select count(*) from pg_stat_activity"
                          + " where datname = :database and wait_event_type = 'Lock'")
                  .param("database", database)
                  .query(Long.class)
                  .single()
              < sessions) {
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
  }

  private static <T> CompletableFuture<T> async(Supplier<T> work) {
    return CompletableFuture.supplyAsync(work, THREADS);
  }

  private static UUID uuid(int number) {
    return UUID.fromString("01900000-0000-7000-8000-%012d".formatted(number));
  }

  private static ExternalReference statsBomb(String id) {
    return new ExternalReference("statsbomb", id);
  }

  private static Match match(UUID id, Season season, Team home, Team away) {
    return new Match(id, season.id(), home.id(), away.id(), KICK_OFF, MatchStatus.FINISHED, null);
  }

  private static IngestionBatchIngested batchOf(ExternalReference match) {
    return new IngestionBatchIngested(
        uuid(20),
        match,
        new SourceEdition(statsBomb("43"), statsBomb(WORLD_CUP_2022)),
        new RawRecordVersion(uuid(21), BigInteger.ONE));
  }

  private static MatchLink link(
      UUID id, ExternalReference match, MatchLinkState state, UUID matchId, Player... players) {
    List<LinkedEntity> linked = new ArrayList<>(List.of(new LinkedEntity(Entity.MATCH, matchId)));
    for (Player player : players) {
      linked.add(new LinkedEntity(Entity.PLAYER, player.id()));
    }
    LinkedTeams teamsTheOldSchemaLacks =
        new LinkedTeams(
            new EntityReference(uuid(98), statsBomb("home")),
            new EntityReference(uuid(99), statsBomb("away")));
    return new MatchLink(
        id, batchOf(match), state, null, teamsTheOldSchemaLacks, linked, List.of(), KICK_OFF);
  }

  private static void saveLinkBeforeTheMigration(String database, MatchLink link) {
    JdbcClient sql = JdbcClient.create(POSTGRES.dataSource(database, CatalogPostgres.ROLE));
    sql.sql(
            "insert into match_links (id, batch_id, data_provider, match_external_id,"
                + " competition_external_id, season_external_id, lineups_raw_record_id,"
                + " lineups_version, state, reason, linked_at) values (:id, :batch, :dataProvider,"
                + " :match, :competition, :season, :lineups, 1, :state, :reason, :linkedAt)")
        .param("id", link.id())
        .param("batch", link.batch().batch())
        .param("dataProvider", link.match().dataProvider())
        .param("match", link.match().id())
        .param("competition", link.batch().edition().competition().id())
        .param("season", link.batch().edition().season().id())
        .param("lineups", link.batch().lineups().id())
        .param("state", link.state().name())
        .param("reason", link.reason())
        .param("linkedAt", link.linkedAt().atOffset(ZoneOffset.UTC))
        .update();
    for (int position = 0; position < link.linked().size(); position++) {
      sql.sql("insert into match_link_entities values (:link, :position, 'LINKED', :type, :entity)")
          .param("link", link.id())
          .param("position", position)
          .param("type", link.linked().get(position).entity().name())
          .param("entity", link.linked().get(position).id())
          .update();
    }
  }

  private static void savePlayerBeforeTheMigration(
      String database, Player player, ExternalReference reference) {
    JdbcClient sql = JdbcClient.create(POSTGRES.dataSource(database, CatalogPostgres.ROLE));
    sql.sql(
            "insert into players (id, name, date_of_birth, nationality)"
                + " values (:id, :name, :dateOfBirth, :nationality)")
        .param("id", player.id())
        .param("name", player.name())
        .param("dateOfBirth", player.dateOfBirth())
        .param("nationality", player.nationality())
        .update();
    sql.sql(
            "insert into external_references (entity_type, data_provider, external_id, entity_id)"
                + " values ('player', :dataProvider, :externalId, :id)")
        .param("dataProvider", reference.dataProvider())
        .param("externalId", reference.id())
        .param("id", player.id())
        .update();
  }

  private static DatedMatch dated(ExternalReference match) {
    return new DatedMatch(match, LocalDate.parse("2025-08-16"));
  }
}
