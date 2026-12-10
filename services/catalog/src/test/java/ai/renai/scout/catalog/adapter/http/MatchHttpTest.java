// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.Match;
import ai.renai.scout.catalog.domain.MatchResult;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.Season;
import ai.renai.scout.catalog.domain.Team;
import ai.renai.scout.catalog.support.CatalogApiContract;
import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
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
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({
  FakeCatalogCache.class,
  FakeCatalogStore.class,
  FakeCatalogSyncStore.class,
  FakeClock.class,
  FakeIdGenerator.class
})
@Execution(ExecutionMode.SAME_THREAD)
class MatchHttpTest {

  private static final String LIST = "/seasons/{id}/matches";
  private static final String ONE = "/matches/{id}";
  private static final String FOOTBALL_DATA = "football-data";
  private static final String SEASON = "season";
  private static final String STATUS = "status";
  private static final String ARSENAL_FC = "Arsenal FC";
  private static final String CHELSEA_FC = "Chelsea FC";
  private static final String HOME_TEAM = "homeTeam";
  private static final String AWAY_TEAM = "awayTeam";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final Team ARSENAL_TEAM =
      Team.named(
              UUID.fromString("01900000-0000-7000-8000-000000000031"),
              ARSENAL_FC,
              Instant.parse("2025-07-01T03:00:00Z"))
          .renamed("Arsenal", Instant.parse("2025-10-01T03:00:00Z"));
  private static final Team CHELSEA_TEAM =
      Team.named(
          UUID.fromString("01900000-0000-7000-8000-000000000032"),
          CHELSEA_FC,
          Instant.parse("2025-07-01T03:00:00Z"));
  private static final UUID ARSENAL = ARSENAL_TEAM.id();
  private static final UUID CHELSEA = CHELSEA_TEAM.id();
  private static final Competition PREMIER_LEAGUE =
      new Competition(
          UUID.fromString("01900000-0000-7000-8000-000000000001"), "Premier League", "England");
  private static final Season SEASON_2025 =
      new Season(
          UUID.fromString("01900000-0000-7000-8000-000000000011"),
          PREMIER_LEAGUE.id(),
          LocalDate.parse("2025-08-15"),
          LocalDate.parse("2026-05-24"));
  private static final Match ON_PENALTIES =
      new Match(
          UUID.fromString("01900000-0000-7000-8000-000000000021"),
          SEASON_2025.id(),
          ARSENAL,
          CHELSEA,
          Instant.parse("2025-08-15T19:00:00Z"),
          MatchStatus.FINISHED,
          new MatchResult(
              new MatchResult.Goals(1, 1),
              new MatchResult.Goals(0, 0),
              new MatchResult.Goals(5, 4)));
  private static final Match IN_REGULAR_TIME =
      new Match(
          UUID.fromString("01900000-0000-7000-8000-000000000022"),
          SEASON_2025.id(),
          CHELSEA,
          ARSENAL,
          Instant.parse("2025-08-23T14:00:00Z"),
          MatchStatus.FINISHED,
          new MatchResult(new MatchResult.Goals(2, 0), null, null));
  private static final Match SCHEDULED =
      new Match(
          UUID.fromString("01900000-0000-7000-8000-000000000023"),
          SEASON_2025.id(),
          ARSENAL,
          CHELSEA,
          Instant.parse("2026-05-24T15:00:00Z"),
          MatchStatus.SCHEDULED,
          null);

  @Autowired private FakeCatalogCache cache;
  @LocalServerPort private int port;

  @Autowired private FakeCatalogStore store;

  @BeforeEach
  void keepOneSeasonWithThreeMatches() {
    cache.clear();
    store.clear();
    store.saveCompetition(PREMIER_LEAGUE, new ExternalReference(FOOTBALL_DATA, "2021"));
    store.saveSeason(SEASON_2025, new ExternalReference(FOOTBALL_DATA, "2403"));
    store.saveTeam(ARSENAL_TEAM, new ExternalReference(FOOTBALL_DATA, "57"));
    store.saveTeam(CHELSEA_TEAM, new ExternalReference(FOOTBALL_DATA, "61"));
    store.saveMatch(SCHEDULED, new ExternalReference(FOOTBALL_DATA, "3"));
    store.saveMatch(ON_PENALTIES, new ExternalReference(FOOTBALL_DATA, "1"));
    store.saveMatch(IN_REGULAR_TIME, new ExternalReference(FOOTBALL_DATA, "2"));
  }

  @Test
  void listsTheMatchesOfTheSeasonByStartWithTheResultOfThoseThatFinished()
      throws IOException, InterruptedException {
    HttpResponse<String> response = get(LIST, "/seasons/" + SEASON_2025.id() + "/matches");

    assertThat(response)
        .returns(200, HttpResponse::statusCode)
        .extracting(MatchHttpTest::body)
        .isEqualTo(
            Map.of(
                "items",
                List.of(onPenaltiesJson(), inRegularTimeJson(), scheduledJson()),
                "offset",
                0,
                "limit",
                50,
                "total",
                3));
  }

  @Test
  void listsThePageOfMatchesThatOffsetAndLimitAskFor() throws IOException, InterruptedException {
    HttpResponse<String> response =
        get(LIST, "/seasons/" + SEASON_2025.id() + "/matches?offset=2&limit=1");

    assertThat(body(response))
        .isEqualTo(Map.of("items", List.of(scheduledJson()), "offset", 2, "limit", 1, "total", 3));
  }

  @ParameterizedTest
  @CsvSource({"offset=-1, offset", "limit=0, limit", "limit=201, limit"})
  void pageOutsideTheRangeIsAnInvalidRequestNamingTheParameter(String query, String parameter)
      throws IOException, InterruptedException {
    HttpResponse<String> response = get(LIST, "/seasons/" + SEASON_2025.id() + "/matches?" + query);

    assertThat(body(response))
        .containsEntry("code", "common.invalid-request")
        .containsEntry(
            "errors",
            List.of(
                Map.of(
                    "parameter",
                    parameter,
                    "detail",
                    "The value is outside the range the parameter accepts.")));
  }

  @Test
  void matchesOfUnknownSeasonAreTheSeasonNotFoundProblem()
      throws IOException, InterruptedException {
    HttpResponse<String> response =
        get(LIST, "/seasons/01900000-0000-7000-8000-0000000000aa/matches");

    assertThat(body(response))
        .containsEntry(STATUS, 404)
        .containsEntry("code", "catalog.season-not-found");
  }

  @Test
  void returnsTheMatchWithTheNameEachTeamHadThenWithoutTheReferencesOfItsTeams()
      throws IOException, InterruptedException {
    HttpResponse<String> response = get(ONE, "/matches/" + ON_PENALTIES.id());

    assertThat(response)
        .returns(200, HttpResponse::statusCode)
        .extracting(MatchHttpTest::body)
        .isEqualTo(onPenaltiesJson());
  }

  @Test
  void unknownIdIsTheMatchNotFoundProblem() throws IOException, InterruptedException {
    HttpResponse<String> response = get(ONE, "/matches/01900000-0000-7000-8000-0000000000aa");

    assertThat(body(response))
        .containsEntry(STATUS, 404)
        .containsEntry("code", "catalog.match-not-found");
  }

  @Test
  void idThatIsNotUuidIsAnInvalidRequestNamingTheId() throws IOException, InterruptedException {
    HttpResponse<String> response = get(ONE, "/matches/537785");

    assertThat(body(response))
        .containsEntry(STATUS, 400)
        .containsEntry(
            "errors",
            List.of(
                Map.of("parameter", "id", "detail", "The value does not have the expected type.")));
  }

  private HttpResponse<String> get(String template, String pathAndQuery)
      throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpResponse<String> response =
          client.send(
              HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery)).build(),
              HttpResponse.BodyHandlers.ofString());
      assertThat(CatalogApiContract.violations("GET", template, response))
          .as("%s keeps contracts/catalog/openapi.yaml", pathAndQuery)
          .isEmpty();
      return response;
    }
  }

  private static Map<String, Object> body(HttpResponse<String> response) {
    return MAPPER.readValue(response.body(), new TypeReference<>() {});
  }

  private static Map<String, Object> onPenaltiesJson() {
    return Map.of(
        "id",
        ON_PENALTIES.id().toString(),
        SEASON,
        SEASON_2025.id().toString(),
        HOME_TEAM,
        teamJson(ARSENAL, ARSENAL_FC),
        AWAY_TEAM,
        teamJson(CHELSEA, CHELSEA_FC),
        "startsAt",
        "2025-08-15T19:00:00Z",
        STATUS,
        "FINISHED",
        "result",
        Map.of(
            "regularTime", goalsJson(1, 1),
            "extraTime", goalsJson(0, 0),
            "penalties", goalsJson(5, 4)));
  }

  private static Map<String, Object> inRegularTimeJson() {
    return Map.of(
        "id",
        IN_REGULAR_TIME.id().toString(),
        SEASON,
        SEASON_2025.id().toString(),
        HOME_TEAM,
        teamJson(CHELSEA, CHELSEA_FC),
        AWAY_TEAM,
        teamJson(ARSENAL, ARSENAL_FC),
        "startsAt",
        "2025-08-23T14:00:00Z",
        STATUS,
        "FINISHED",
        "result",
        Map.of("regularTime", goalsJson(2, 0)));
  }

  private static Map<String, Object> scheduledJson() {
    return Map.of(
        "id",
        SCHEDULED.id().toString(),
        SEASON,
        SEASON_2025.id().toString(),
        HOME_TEAM,
        teamJson(ARSENAL, "Arsenal"),
        AWAY_TEAM,
        teamJson(CHELSEA, CHELSEA_FC),
        "startsAt",
        "2026-05-24T15:00:00Z",
        STATUS,
        "SCHEDULED");
  }

  private static Map<String, Object> teamJson(UUID id, String name) {
    return Map.of("id", id.toString(), "name", name);
  }

  private static Map<String, Object> goalsJson(int home, int away) {
    return Map.of("home", home, "away", away);
  }
}
