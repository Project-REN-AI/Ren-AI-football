// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.Player;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.domain.ProvidedMatch;
import ai.renai.scout.catalog.domain.ProvidedSeason;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.domain.SquadMembership;
import ai.renai.scout.catalog.support.CatalogApiContract;
import ai.renai.scout.catalog.support.CatalogSyncManagement;
import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeCatalogLock;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeDataProvider;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({
  FakeCatalogCache.class,
  FakeCatalogLock.class,
  FakeCatalogStore.class,
  FakeCatalogSyncStore.class,
  FakeClock.class,
  FakeDataProvider.class,
  FakeIdGenerator.class
})
@Execution(ExecutionMode.SAME_THREAD)
class PlayerHttpTest {

  private static final String FOOTBALL_DATA = "football-data";
  private static final String STATSBOMB = "statsbomb";
  private static final String ONE = "/players/{id}";
  private static final String SQUAD = "/teams/{id}/squad";
  private static final String SQUADS = "/players/{id}/squads";
  private static final String UNKNOWN = "01900000-0000-7000-8000-0000000000aa";
  private static final String NAME = "name";
  private static final String STATUS = "status";
  private static final String CODE = "code";
  private static final String PLAYER = "player";
  private static final String TEAM = "team";
  private static final String SHIRT_NUMBER = "shirtNumber";
  private static final String SQUADS_OF = "/squads";
  private static final String SEASON_KEY = "season";
  private static final String PLAYERS = "/players/";
  private static final String TEAMS = "/teams/";
  private static final String SAKA_NAME = "Bukayo Saka";
  private static final String RICE_NAME = "Declan Rice";
  private static final String JORGINHO_NAME = "Jorginho";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final ExternalReference SEASON_2025 = new ExternalReference(FOOTBALL_DATA, "2403");
  private static final ExternalReference SEASON_2024 = new ExternalReference(FOOTBALL_DATA, "2287");
  private static final ProvidedTeam ARSENAL =
      new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "57"), "Arsenal FC");
  private static final ProvidedTeam CHELSEA =
      new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "61"), "Chelsea FC");
  private static final Player SAKA =
      new Player(
          UUID.fromString("01900000-0000-7000-8000-000000000041"),
          SAKA_NAME,
          LocalDate.parse("2001-09-05"),
          "England");
  private static final Player RICE =
      new Player(UUID.fromString("01900000-0000-7000-8000-000000000042"), RICE_NAME, null, null);
  private static final Player JORGINHO =
      new Player(
          UUID.fromString("01900000-0000-7000-8000-000000000043"), JORGINHO_NAME, null, "Italy");
  private static final String WRONG_TYPE = "The value does not have the expected type.";
  private static final String RANGE = "The value is outside the range the parameter accepts.";
  private static final String MISSING = "The required parameter is missing.";

  @Autowired private FakeCatalogCache cache;
  @LocalServerPort private int port;
  @LocalManagementPort private int managementPort;

  @Autowired private FakeCatalogStore catalog;
  @Autowired private FakeCatalogSyncStore syncs;
  @Autowired private FakeDataProvider dataProvider;

  @BeforeEach
  void startEmpty() {
    cache.clear();
    catalog.clear();
    syncs.clear();
    dataProvider.clear();
  }

  @Test
  void playerHasItsNameDateOfBirthAndNationalityWithoutItsReference()
      throws IOException, InterruptedException {
    catalog.savePlayer(SAKA, new ExternalReference(STATSBOMB, "3468"));

    Map<String, Object> player = body(get(ONE, PLAYERS + SAKA.id()));

    assertThat(player)
        .isEqualTo(
            Map.of(
                "id",
                SAKA.id().toString(),
                NAME,
                SAKA_NAME,
                "dateOfBirth",
                "2001-09-05",
                "nationality",
                "England"));
  }

  @Test
  void playerWithoutDateOfBirthNorNationalityHasOnlyItsName()
      throws IOException, InterruptedException {
    catalog.savePlayer(RICE, new ExternalReference(STATSBOMB, "1"));

    Map<String, Object> player = body(get(ONE, PLAYERS + RICE.id()));

    assertThat(player).isEqualTo(Map.of("id", RICE.id().toString(), NAME, RICE_NAME));
  }

  @Test
  void unknownPlayerIsThePlayerNotFoundProblem() throws IOException, InterruptedException {
    Map<String, Object> problem = body(get(ONE, PLAYERS + UNKNOWN));

    assertThat(problem)
        .containsEntry(STATUS, 404)
        .containsEntry(CODE, "catalog.player-not-found")
        .containsEntry("detail", "No player has the id " + UNKNOWN + ".")
        .containsEntry("instance", PLAYERS + UNKNOWN);
  }

  @Test
  void squadListsThePlayersOfTheTeamInTheSeasonByNameWithShirtNumberAndPosition()
      throws IOException, InterruptedException {
    Ids ids = syncWithSquads();

    PageBody page = page(get(SQUAD, squadPath(ids.arsenal(), ids.season2025())));

    assertThat(List.of(page.items(), page.offset(), page.limit(), page.total()))
        .containsExactly(
            List.of(
                Map.of(
                    PLAYER,
                    Map.of("id", SAKA.id().toString(), NAME, SAKA_NAME),
                    SHIRT_NUMBER,
                    7,
                    "position",
                    "Right Wing"),
                Map.of(PLAYER, Map.of("id", RICE.id().toString(), NAME, RICE_NAME)),
                Map.of(
                    PLAYER,
                    Map.of("id", JORGINHO.id().toString(), NAME, JORGINHO_NAME),
                    SHIRT_NUMBER,
                    20)),
            0,
            50,
            3);
  }

  @Test
  void squadListsThePageThatOffsetAndLimitAskFor() throws IOException, InterruptedException {
    Ids ids = syncWithSquads();

    PageBody page =
        page(get(SQUAD, squadPath(ids.arsenal(), ids.season2025()) + "&offset=1&limit=1"));

    assertThat(List.of(playerNames(page), page.total())).containsExactly(List.of(RICE_NAME), 3);
  }

  @Test
  void playerWithMoreThanOneSquadInTheSameSeasonIsInBoth()
      throws IOException, InterruptedException {
    Ids ids = syncWithSquads();

    List<List<Object>> squads =
        List.of(
            playerNames(page(get(SQUAD, squadPath(ids.arsenal(), ids.season2025())))),
            playerNames(page(get(SQUAD, squadPath(ids.chelsea(), ids.season2025())))),
            playerNames(page(get(SQUAD, squadPath(ids.arsenal(), ids.season2024())))));

    assertThat(squads)
        .containsExactly(
            List.of(SAKA_NAME, RICE_NAME, JORGINHO_NAME), List.of(JORGINHO_NAME), List.of());
  }

  @Test
  void squadOfUnknownTeamIsTheTeamNotFoundProblem() throws IOException, InterruptedException {
    Ids ids = syncWithSquads();

    Map<String, Object> problem = body(get(SQUAD, squadPath(UNKNOWN, ids.season2025())));

    assertThat(problem).containsEntry(STATUS, 404).containsEntry(CODE, "catalog.team-not-found");
  }

  @Test
  void squadInUnknownSeasonIsTheSeasonNotFoundProblem() throws IOException, InterruptedException {
    Ids ids = syncWithSquads();

    Map<String, Object> problem = body(get(SQUAD, squadPath(ids.arsenal(), UNKNOWN)));

    assertThat(problem)
        .containsEntry(STATUS, 404)
        .containsEntry(CODE, "catalog.season-not-found")
        .containsEntry("instance", TEAMS + ids.arsenal() + "/squad");
  }

  @Test
  void squadsOfThePlayerListTheTeamAndTheSeasonLatestSeasonFirstThenByTeamName()
      throws IOException, InterruptedException {
    Ids ids = syncWithSquads();
    catalog.saveSquadMembership(
        new SquadMembership(
            JORGINHO,
            UUID.fromString(ids.arsenal()),
            UUID.fromString(ids.season2024()),
            null,
            null));

    PageBody page = page(get(SQUADS, PLAYERS + JORGINHO.id() + SQUADS_OF));

    assertThat(List.of(page.items(), page.offset(), page.limit(), page.total()))
        .containsExactly(
            List.of(
                Map.of(
                    TEAM,
                    Map.of("id", ids.arsenal(), NAME, "Arsenal FC"),
                    SEASON_KEY,
                    seasonBody(ids.season2025(), ids.competition(), "2025/26"),
                    SHIRT_NUMBER,
                    20),
                Map.of(
                    TEAM,
                    Map.of("id", ids.chelsea(), NAME, "Chelsea FC"),
                    SEASON_KEY,
                    seasonBody(ids.season2025(), ids.competition(), "2025/26"),
                    SHIRT_NUMBER,
                    5,
                    "position",
                    "Center Defensive Midfield"),
                Map.of(
                    TEAM,
                    Map.of("id", ids.arsenal(), NAME, "Arsenal FC"),
                    SEASON_KEY,
                    seasonBody(ids.season2024(), ids.competition(), "2024/25"))),
            0,
            50,
            3);
  }

  @Test
  void squadsOfThePlayerListThePageThatOffsetAndLimitAskFor()
      throws IOException, InterruptedException {
    Ids ids = syncWithSquads();

    PageBody page = page(get(SQUADS, PLAYERS + JORGINHO.id() + "/squads?offset=1&limit=1"));

    assertThat(List.of(teamIds(page), page.offset(), page.limit(), page.total()))
        .containsExactly(List.of(ids.chelsea()), 1, 1, 2);
  }

  @Test
  void playerWithoutSquadHasAnEmptyPage() throws IOException, InterruptedException {
    catalog.savePlayer(SAKA, new ExternalReference(STATSBOMB, "3468"));

    PageBody page = page(get(SQUADS, PLAYERS + SAKA.id() + SQUADS_OF));

    assertThat(List.of(page.items(), page.total())).containsExactly(List.of(), 0);
  }

  @Test
  void squadsOfUnknownPlayerAreThePlayerNotFoundProblem() throws IOException, InterruptedException {
    Map<String, Object> problem = body(get(SQUADS, PLAYERS + UNKNOWN + SQUADS_OF));

    assertThat(problem)
        .containsEntry(STATUS, 404)
        .containsEntry(CODE, "catalog.player-not-found")
        .containsEntry("instance", PLAYERS + UNKNOWN + SQUADS_OF);
  }

  @ParameterizedTest
  @CsvSource({
    "/players/3468, " + ONE + ", id, " + WRONG_TYPE,
    "/teams/57/squad?season=" + UNKNOWN + ", " + SQUAD + ", id, " + WRONG_TYPE,
    TEAMS + UNKNOWN + "/squad?season=2403, " + SQUAD + ", season, " + WRONG_TYPE,
    TEAMS + UNKNOWN + "/squad, " + SQUAD + ", season, " + MISSING,
    TEAMS + UNKNOWN + "/squad?season=" + UNKNOWN + "&limit=201, " + SQUAD + ", limit, " + RANGE,
    TEAMS + UNKNOWN + "/squad?season=" + UNKNOWN + "&offset=-1, " + SQUAD + ", offset, " + RANGE,
    "/players/3468" + SQUADS_OF + ", " + SQUADS + ", id, " + WRONG_TYPE,
    PLAYERS + UNKNOWN + "/squads?limit=0, " + SQUADS + ", limit, " + RANGE,
    PLAYERS + UNKNOWN + "/squads?offset=-1, " + SQUADS + ", offset, " + RANGE
  })
  void invalidIdSeasonOrPageIsAnInvalidRequestNamingTheParameter(
      String path, String template, String parameter, String detail)
      throws IOException, InterruptedException {
    Map<String, Object> problem = body(get(template, path));

    assertThat(problem)
        .containsEntry(STATUS, 400)
        .containsEntry(CODE, "common.invalid-request")
        .containsEntry("errors", List.of(Map.of("parameter", parameter, "detail", detail)));
  }

  private Ids syncWithSquads() throws IOException, InterruptedException {
    dataProvider.provide(
        "PL",
        new ProvidedCompetition(
            new ExternalReference(FOOTBALL_DATA, "2021"),
            "Premier League",
            "England",
            List.of(
                new ProvidedSeason(
                    SEASON_2025, LocalDate.parse("2025-08-15"), LocalDate.parse("2026-05-24")),
                new ProvidedSeason(
                    SEASON_2024, LocalDate.parse("2024-08-16"), LocalDate.parse("2025-05-25"))),
            List.of(
                new ProvidedMatch(
                    new ExternalReference(FOOTBALL_DATA, "1"),
                    SEASON_2025,
                    ARSENAL,
                    CHELSEA,
                    Instant.parse("2025-08-17T15:30:00Z"),
                    MatchStatus.SCHEDULED,
                    null),
                new ProvidedMatch(
                    new ExternalReference(FOOTBALL_DATA, "2"),
                    SEASON_2024,
                    ARSENAL,
                    CHELSEA,
                    Instant.parse("2024-08-17T15:30:00Z"),
                    MatchStatus.SCHEDULED,
                    null))));
    CatalogSyncManagement management = new CatalogSyncManagement(managementPort);
    management.finished(management.startSync());
    UUID arsenal = catalog.teamReferencedBy(ARSENAL.reference()).orElseThrow().id();
    UUID chelsea = catalog.teamReferencedBy(CHELSEA.reference()).orElseThrow().id();
    UUID season2025 = catalog.seasonReferencedBy(SEASON_2025).orElseThrow().id();
    catalog.savePlayer(SAKA, new ExternalReference(STATSBOMB, "3468"));
    catalog.savePlayer(RICE, new ExternalReference(STATSBOMB, "1"));
    catalog.savePlayer(JORGINHO, new ExternalReference(STATSBOMB, "2"));
    catalog.saveSquadMembership(new SquadMembership(JORGINHO, arsenal, season2025, 20, null));
    catalog.saveSquadMembership(new SquadMembership(SAKA, arsenal, season2025, 7, "Right Wing"));
    catalog.saveSquadMembership(new SquadMembership(RICE, arsenal, season2025, null, null));
    catalog.saveSquadMembership(
        new SquadMembership(JORGINHO, chelsea, season2025, 5, "Center Defensive Midfield"));
    return new Ids(
        arsenal.toString(),
        chelsea.toString(),
        season2025.toString(),
        catalog.seasonReferencedBy(SEASON_2024).orElseThrow().id().toString(),
        catalog.seasonReferencedBy(SEASON_2025).orElseThrow().competition().toString());
  }

  private record Ids(
      String arsenal, String chelsea, String season2025, String season2024, String competition) {}

  private static Map<String, Object> seasonBody(String id, String competition, String label) {
    return Map.of("id", id, "competition", competition, "label", label);
  }

  private static List<Object> teamIds(PageBody page) {
    return page.items().stream()
        .map(item -> ((Map<?, ?>) Objects.requireNonNull(item.get(TEAM))).get("id"))
        .map(Object.class::cast)
        .toList();
  }

  private static String squadPath(String team, String season) {
    return TEAMS + team + "/squad?season=" + season;
  }

  private static List<Object> playerNames(PageBody page) {
    return page.items().stream()
        .map(item -> ((Map<?, ?>) Objects.requireNonNull(item.get(PLAYER))).get(NAME))
        .map(Object.class::cast)
        .toList();
  }

  private static PageBody page(HttpResponse<String> response) {
    return MAPPER.readValue(response.body(), PageBody.class);
  }

  private record PageBody(List<Map<String, Object>> items, int offset, int limit, int total) {}

  private HttpResponse<String> get(String template, String path)
      throws IOException, InterruptedException {
    HttpResponse<String> response = send(path);
    assertThat(CatalogApiContract.violations("GET", template, response))
        .as("%s keeps contracts/catalog/openapi.yaml", path)
        .isEmpty();
    return response;
  }

  private HttpResponse<String> send(String path) throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }

  private static Map<String, Object> body(HttpResponse<String> response) {
    return MAPPER.readValue(response.body(), new TypeReference<>() {});
  }
}
