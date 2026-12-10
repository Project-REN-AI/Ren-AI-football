// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.CatalogSync;
import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.CompetitionOutcome;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.Season;
import ai.renai.scout.catalog.domain.SyncTrigger;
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
class SeasonHttpTest {

  private static final String LIST = "/competitions/{id}/seasons";
  private static final String ONE = "/seasons/{id}";
  private static final String FOOTBALL_DATA = "football-data";
  private static final String UPDATED_AT = "2026-01-01T04:18:30Z";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final Competition PREMIER_LEAGUE =
      new Competition(
          UUID.fromString("01900000-0000-7000-8000-000000000001"), "Premier League", "England");
  private static final Competition BUNDESLIGA =
      new Competition(
          UUID.fromString("01900000-0000-7000-8000-000000000002"), "Bundesliga", "Germany");
  private static final Season SEASON_2025 =
      new Season(
          UUID.fromString("01900000-0000-7000-8000-000000000011"),
          PREMIER_LEAGUE.id(),
          LocalDate.parse("2025-08-15"),
          LocalDate.parse("2026-05-24"));
  private static final Season SEASON_2024 =
      new Season(
          UUID.fromString("01900000-0000-7000-8000-000000000012"),
          PREMIER_LEAGUE.id(),
          LocalDate.parse("2024-08-16"),
          LocalDate.parse("2025-05-25"));
  private static final Season BUNDESLIGA_2026 =
      new Season(
          UUID.fromString("01900000-0000-7000-8000-000000000013"),
          BUNDESLIGA.id(),
          LocalDate.parse("2026-01-17"),
          LocalDate.parse("2026-12-06"));

  @Autowired private FakeCatalogCache cache;
  @LocalServerPort private int port;

  @Autowired private FakeCatalogStore store;
  @Autowired private FakeCatalogSyncStore syncs;

  @BeforeEach
  void keepTwoCompetitionsWithTheirSeasonsAndOneSyncOfThePremierLeague() {
    cache.clear();
    store.clear();
    syncs.clear();
    store.saveCompetition(PREMIER_LEAGUE, new ExternalReference(FOOTBALL_DATA, "2021"));
    store.saveCompetition(BUNDESLIGA, new ExternalReference(FOOTBALL_DATA, "2002"));
    store.saveSeason(SEASON_2024, new ExternalReference(FOOTBALL_DATA, "2287"));
    store.saveSeason(SEASON_2025, new ExternalReference(FOOTBALL_DATA, "2403"));
    store.saveSeason(BUNDESLIGA_2026, new ExternalReference(FOOTBALL_DATA, "2406"));
    syncs.save(
        new CatalogSync(
            UUID.fromString("01900000-0000-7000-8000-000000000099"),
            SyncTrigger.SCHEDULED,
            Instant.parse(UPDATED_AT).minusSeconds(90),
            Instant.parse(UPDATED_AT),
            List.of("PL"),
            List.of(
                new CompetitionOutcome(
                    "PL", CompetitionOutcome.Status.SYNCED, null, PREMIER_LEAGUE.id()))));
  }

  @Test
  void listsTheSeasonsOfTheCompetitionThatStartsLastFirstWithWhenTheyWereUpdated()
      throws IOException, InterruptedException {
    HttpResponse<String> response = get(LIST, "/competitions/" + PREMIER_LEAGUE.id() + "/seasons");

    assertThat(response)
        .returns(200, HttpResponse::statusCode)
        .extracting(SeasonHttpTest::body)
        .isEqualTo(
            Map.of(
                "items",
                List.of(
                    seasonJson(SEASON_2025, "2025/26", UPDATED_AT),
                    seasonJson(SEASON_2024, "2024/25", UPDATED_AT)),
                "offset",
                0,
                "limit",
                50,
                "total",
                2));
  }

  @Test
  void listsThePageOfSeasonsThatOffsetAndLimitAskFor() throws IOException, InterruptedException {
    HttpResponse<String> response =
        get(LIST, "/competitions/" + PREMIER_LEAGUE.id() + "/seasons?offset=1&limit=1");

    assertThat(body(response))
        .containsEntry("items", List.of(seasonJson(SEASON_2024, "2024/25", UPDATED_AT)))
        .containsEntry("total", 2);
  }

  @ParameterizedTest
  @CsvSource({"offset=-1, offset", "limit=0, limit", "limit=201, limit"})
  void pageOutsideTheRangeIsAnInvalidRequestNamingTheParameter(String query, String parameter)
      throws IOException, InterruptedException {
    HttpResponse<String> response =
        get(LIST, "/competitions/" + PREMIER_LEAGUE.id() + "/seasons?" + query);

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
  void seasonsOfUnknownCompetitionAreTheCompetitionNotFoundProblem()
      throws IOException, InterruptedException {
    HttpResponse<String> response =
        get(LIST, "/competitions/01900000-0000-7000-8000-0000000000aa/seasons");

    assertThat(body(response))
        .containsEntry("status", 404)
        .containsEntry("code", "catalog.competition-not-found");
  }

  @Test
  void returnsTheSeasonWithTheIdAndWhenItWasUpdated() throws IOException, InterruptedException {
    HttpResponse<String> response = get(ONE, "/seasons/" + SEASON_2025.id());

    assertThat(response)
        .returns(200, HttpResponse::statusCode)
        .extracting(SeasonHttpTest::body)
        .isEqualTo(seasonJson(SEASON_2025, "2025/26", UPDATED_AT));
  }

  @Test
  void returnsTheSeasonOfCompetitionNoSyncHasSyncedWithoutUpdate()
      throws IOException, InterruptedException {
    HttpResponse<String> response = get(ONE, "/seasons/" + BUNDESLIGA_2026.id());

    assertThat(body(response))
        .isEqualTo(
            Map.of(
                "id", BUNDESLIGA_2026.id().toString(),
                "competition", BUNDESLIGA.id().toString(),
                "label", "2026",
                "startDate", "2026-01-17",
                "endDate", "2026-12-06"));
  }

  @Test
  void unknownIdIsTheSeasonNotFoundProblem() throws IOException, InterruptedException {
    HttpResponse<String> response = get(ONE, "/seasons/01900000-0000-7000-8000-0000000000aa");

    assertThat(body(response))
        .containsEntry("status", 404)
        .containsEntry("code", "catalog.season-not-found");
  }

  @Test
  void idThatIsNotUuidIsAnInvalidRequestNamingTheId() throws IOException, InterruptedException {
    HttpResponse<String> response = get(ONE, "/seasons/2403");

    assertThat(body(response))
        .containsEntry("status", 400)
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

  private static Map<String, Object> seasonJson(Season season, String label, String updatedAt) {
    return Map.of(
        "id", season.id().toString(),
        "competition", season.competition().toString(),
        "label", label,
        "startDate", season.startDate().toString(),
        "endDate", season.endDate().toString(),
        "updatedAt", updatedAt);
  }
}
