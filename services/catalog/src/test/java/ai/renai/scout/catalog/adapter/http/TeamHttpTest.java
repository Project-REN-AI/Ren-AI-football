// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.domain.ProvidedMatch;
import ai.renai.scout.catalog.domain.ProvidedSeason;
import ai.renai.scout.catalog.domain.ProvidedTeam;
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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
class TeamHttpTest {

  private static final String PL = "PL";
  private static final String FOOTBALL_DATA = "football-data";
  private static final String LIST = "/seasons/{id}/teams";
  private static final String ONE = "/teams/{id}";
  private static final String MATCH_PATH = "/matches/{id}";
  private static final String NAME = "name";
  private static final String ARSENAL_FC = "Arsenal FC";
  private static final String ARSENAL_NOW = "Arsenal";
  private static final String OPENING_DAY = "2025-08-15T19:00:00Z";
  private static final String SEASONS = "/seasons/";
  private static final String STATUS = "status";
  private static final String CODE = "code";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final ExternalReference SEASON_2024 = new ExternalReference(FOOTBALL_DATA, "2287");
  private static final ExternalReference SEASON_2025 = new ExternalReference(FOOTBALL_DATA, "2403");
  private static final ExternalReference ARSENAL = new ExternalReference(FOOTBALL_DATA, "57");
  private static final ProvidedTeam CHELSEA =
      new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "61"), "Chelsea FC");
  private static final ProvidedTeam ASTON_VILLA =
      new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "58"), "Aston Villa FC");
  private static final String WRONG_TYPE = "The value does not have the expected type.";
  private static final String RANGE = "The value is outside the range the parameter accepts.";
  private static final Duration UNTIL_RENAMING = Duration.ofDays(30);

  @Autowired private FakeCatalogCache cache;
  @LocalServerPort private int port;
  @LocalManagementPort private int managementPort;

  @Autowired private FakeCatalogStore catalog;
  @Autowired private FakeCatalogSyncStore syncs;
  @Autowired private FakeDataProvider dataProvider;
  @Autowired private FakeClock clock;

  @BeforeEach
  void startEmpty() {
    cache.clear();
    catalog.clear();
    syncs.clear();
    dataProvider.clear();
  }

  @Test
  void listsTheTeamsOfTheSeasonByCurrentNameWithoutTheirReferences()
      throws IOException, InterruptedException {
    sync(
        match("1", SEASON_2025, team(ARSENAL_FC), CHELSEA, OPENING_DAY),
        match("2", SEASON_2025, ASTON_VILLA, CHELSEA, "2025-08-23T14:00:00Z"),
        match("3", SEASON_2024, CHELSEA, ASTON_VILLA, "2024-08-17T14:00:00Z"));

    PageBody page = page(get(LIST, SEASONS + seasonId(0) + "/teams"));

    assertThat(List.of(names(page), page.total(), page.offset(), page.limit()))
        .containsExactly(List.of(ARSENAL_FC, "Aston Villa FC", "Chelsea FC"), 3, 0, 50);
  }

  @Test
  void listsThePageOfTeamsThatOffsetAndLimitAskFor() throws IOException, InterruptedException {
    sync(
        match("1", SEASON_2025, team(ARSENAL_FC), CHELSEA, OPENING_DAY),
        match("2", SEASON_2025, ASTON_VILLA, CHELSEA, "2025-08-23T14:00:00Z"));

    PageBody page = page(get(LIST, SEASONS + seasonId(0) + "/teams?offset=1&limit=1"));

    assertThat(List.of(names(page), page.total())).containsExactly(List.of("Aston Villa FC"), 3);
  }

  @Test
  void syncThatSeesAnotherNameShowsItOnTheNewMatchAndKeepsTheFormerOneOnTheOldMatch()
      throws IOException, InterruptedException {
    sync(match("1", SEASON_2025, team(ARSENAL_FC), CHELSEA, OPENING_DAY));
    clock.advance(UNTIL_RENAMING);

    sync(
        match("1", SEASON_2025, team(ARSENAL_NOW), CHELSEA, OPENING_DAY),
        match("2", SEASON_2025, CHELSEA, team(ARSENAL_NOW), "2099-05-24T15:00:00Z"));

    List<Map<String, Object>> matches =
        page(get("/seasons/{id}/matches", SEASONS + seasonId(0) + "/matches")).items();
    assertThat(
            List.of(
                teamName(body(get(MATCH_PATH, "/matches/" + matches.get(0).get("id"))), "homeTeam"),
                teamName(
                    body(get(MATCH_PATH, "/matches/" + matches.get(1).get("id"))), "awayTeam")))
        .containsExactly(ARSENAL_FC, ARSENAL_NOW);
  }

  @Test
  void teamHasItsCurrentNameTheFormerOnesWithTheirPeriodAndItsSeasons()
      throws IOException, InterruptedException {
    final Instant firstSync = clock.now();
    sync(
        match("1", SEASON_2025, team(ARSENAL_FC), CHELSEA, OPENING_DAY),
        match("3", SEASON_2024, team(ARSENAL_FC), CHELSEA, "2024-08-17T14:00:00Z"));
    clock.advance(UNTIL_RENAMING);
    Instant renamingSync = clock.now();
    sync(match("2", SEASON_2025, CHELSEA, team(ARSENAL_NOW), "2099-05-24T15:00:00Z"));
    String arsenal = teamIdNamed(ARSENAL_NOW);

    Map<String, Object> team = body(get(ONE, "/teams/" + arsenal));

    assertThat(team)
        .isEqualTo(
            Map.of(
                "id",
                arsenal,
                NAME,
                Map.of(NAME, ARSENAL_NOW, "since", renamingSync.toString()),
                "formerNames",
                List.of(
                    Map.of(
                        NAME,
                        ARSENAL_FC,
                        "since",
                        firstSync.toString(),
                        "until",
                        renamingSync.toString())),
                "seasons",
                List.of(seasonJson(0, "2025/26"), seasonJson(1, "2024/25"))));
  }

  @Test
  void unknownTeamIsTheTeamNotFoundProblem() throws IOException, InterruptedException {
    Map<String, Object> problem = body(get(ONE, "/teams/01900000-0000-7000-8000-0000000000aa"));

    assertThat(problem)
        .containsEntry(STATUS, 404)
        .containsEntry(CODE, "catalog.team-not-found")
        .containsEntry("detail", "No team has the id 01900000-0000-7000-8000-0000000000aa.");
  }

  @Test
  void teamsOfUnknownSeasonAreTheSeasonNotFoundProblem() throws IOException, InterruptedException {
    Map<String, Object> problem =
        body(get(LIST, "/seasons/01900000-0000-7000-8000-0000000000aa/teams"));

    assertThat(problem).containsEntry(STATUS, 404).containsEntry(CODE, "catalog.season-not-found");
  }

  @ParameterizedTest
  @CsvSource({
    "/teams/57, " + ONE + ", id, " + WRONG_TYPE,
    "/seasons/2403/teams, " + LIST + ", id, " + WRONG_TYPE,
    "/seasons/01900000-0000-7000-8000-0000000000aa/teams?limit=201, " + LIST + ", limit, " + RANGE,
    "/seasons/01900000-0000-7000-8000-0000000000aa/teams?offset=-1, " + LIST + ", offset, " + RANGE
  })
  void invalidIdOrPageIsAnInvalidRequestNamingTheParameter(
      String path, String template, String parameter, String detail)
      throws IOException, InterruptedException {
    Map<String, Object> problem = body(get(template, path));

    assertThat(problem)
        .containsEntry(STATUS, 400)
        .containsEntry(CODE, "common.invalid-request")
        .containsEntry("errors", List.of(Map.of("parameter", parameter, "detail", detail)));
  }

  private static ProvidedTeam team(String nameOfArsenal) {
    return new ProvidedTeam(ARSENAL, nameOfArsenal);
  }

  private static ProvidedMatch match(
      String id, ExternalReference season, ProvidedTeam home, ProvidedTeam away, String startsAt) {
    return new ProvidedMatch(
        new ExternalReference(FOOTBALL_DATA, id),
        season,
        home,
        away,
        Instant.parse(startsAt),
        MatchStatus.SCHEDULED,
        null);
  }

  private void sync(ProvidedMatch... matches) throws IOException, InterruptedException {
    dataProvider.provide(
        PL,
        new ProvidedCompetition(
            new ExternalReference(FOOTBALL_DATA, "2021"),
            "Premier League",
            "England",
            List.of(
                new ProvidedSeason(
                    SEASON_2025, LocalDate.parse("2025-08-15"), LocalDate.parse("2026-05-24")),
                new ProvidedSeason(
                    SEASON_2024, LocalDate.parse("2024-08-16"), LocalDate.parse("2025-05-25"))),
            List.of(matches)));
    CatalogSyncManagement management = new CatalogSyncManagement(managementPort);
    management.finished(management.startSync());
  }

  private String seasonId(int index) throws IOException, InterruptedException {
    return String.valueOf(
        page(send("/competitions/" + competitionId() + "/seasons")).items().get(index).get("id"));
  }

  private String competitionId() throws IOException, InterruptedException {
    return String.valueOf(page(send("/competitions")).items().getFirst().get("id"));
  }

  private Map<String, Object> seasonJson(int index, String label)
      throws IOException, InterruptedException {
    return Map.of("id", seasonId(index), "competition", competitionId(), "label", label);
  }

  private String teamIdNamed(String name) throws IOException, InterruptedException {
    return page(send(SEASONS + seasonId(0) + "/teams")).items().stream()
        .filter(team -> name.equals(team.get(NAME)))
        .map(team -> String.valueOf(team.get("id")))
        .findFirst()
        .orElseThrow();
  }

  private static String teamName(Map<String, Object> match, String side) {
    return String.valueOf(((Map<?, ?>) Objects.requireNonNull(match.get(side))).get(NAME));
  }

  private static List<Object> names(PageBody page) {
    return page.items().stream().map(team -> team.get(NAME)).toList();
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
