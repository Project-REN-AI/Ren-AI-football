// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.ExternalReference;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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
class CompetitionHttpTest {

  private static final String LIST = "/competitions";
  private static final String ONE = "/competitions/{id}";
  private static final String LIMIT = "limit";
  private static final String OUT_OF_RANGE =
      "The value is outside the range the parameter accepts.";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final Competition PREMIER_LEAGUE =
      new Competition(
          UUID.fromString("01900000-0000-7000-8000-000000000001"), "Premier League", "England");
  private static final Competition BUNDESLIGA =
      new Competition(
          UUID.fromString("01900000-0000-7000-8000-000000000002"), "Bundesliga", "Germany");
  private static final Competition PRIMEIRA_LIGA =
      new Competition(
          UUID.fromString("01900000-0000-7000-8000-000000000003"), "Primeira Liga", "Portugal");

  @Autowired private FakeCatalogCache cache;
  @LocalServerPort private int port;

  @Autowired private FakeCatalogStore store;

  @BeforeEach
  void keepThreeCompetitions() {
    cache.clear();
    store.clear();
    store.saveCompetition(PRIMEIRA_LIGA, new ExternalReference("football-data", "2017"));
    store.saveCompetition(PREMIER_LEAGUE, new ExternalReference("football-data", "2021"));
    store.saveCompetition(BUNDESLIGA, new ExternalReference("football-data", "2002"));
  }

  @Test
  void listsTheFirstFiftyCompetitionsByNameWhenNoPageIsAskedFor()
      throws IOException, InterruptedException {
    HttpResponse<String> response = get(LIST, LIST);

    assertThat(response)
        .returns(200, HttpResponse::statusCode)
        .extracting(CompetitionHttpTest::body)
        .isEqualTo(
            Map.of(
                "items",
                List.of(
                    competitionJson(BUNDESLIGA),
                    competitionJson(PREMIER_LEAGUE),
                    competitionJson(PRIMEIRA_LIGA)),
                "offset",
                0,
                "limit",
                50,
                "total",
                3));
  }

  @Test
  void listsThePageThatOffsetAndLimitAskFor() throws IOException, InterruptedException {
    HttpResponse<String> response = get(LIST, LIST + "?offset=1&limit=1");

    assertThat(body(response))
        .isEqualTo(
            Map.of(
                "items",
                List.of(competitionJson(PREMIER_LEAGUE)),
                "offset",
                1,
                LIMIT,
                1,
                "total",
                3));
  }

  @Test
  void listsAnEmptyPageAfterTheLastCompetitionWithTheTotal()
      throws IOException, InterruptedException {
    HttpResponse<String> response = get(LIST, LIST + "?offset=3&limit=200");

    assertThat(body(response))
        .isEqualTo(Map.of("items", List.of(), "offset", 3, LIMIT, 200, "total", 3));
  }

  @ParameterizedTest
  @CsvSource({"offset=-1, offset", "limit=0, limit", "limit=201, limit"})
  void pageOutsideTheRangeIsAnInvalidRequestNamingTheParameter(String query, String parameter)
      throws IOException, InterruptedException {
    HttpResponse<String> response = get(LIST, LIST + "?" + query);

    assertThat(body(response))
        .containsEntry("status", 400)
        .containsEntry("code", "common.invalid-request")
        .containsEntry("errors", List.of(Map.of("parameter", parameter, "detail", OUT_OF_RANGE)));
  }

  @Test
  void pageThatIsNotNumericIsAnInvalidRequestNamingTheParameter()
      throws IOException, InterruptedException {
    HttpResponse<String> response = get(LIST, LIST + "?limit=ten");

    assertThat(body(response))
        .containsEntry("code", "common.invalid-request")
        .containsEntry(
            "errors",
            List.of(
                Map.of(
                    "parameter", LIMIT, "detail", "The value does not have the expected type.")));
  }

  @Test
  void returnsTheCompetitionWithTheIdWithoutItsExternalReference()
      throws IOException, InterruptedException {
    HttpResponse<String> response = get(ONE, LIST + "/" + PREMIER_LEAGUE.id());

    assertThat(response)
        .returns(200, HttpResponse::statusCode)
        .returns(Optional.of("application/json"), r -> r.headers().firstValue("Content-Type"))
        .extracting(CompetitionHttpTest::body)
        .isEqualTo(competitionJson(PREMIER_LEAGUE));
  }

  @Test
  void unknownIdIsTheCompetitionNotFoundProblem() throws IOException, InterruptedException {
    HttpResponse<String> response = get(ONE, LIST + "/01900000-0000-7000-8000-0000000000aa");

    assertThat(body(response))
        .containsEntry("status", 404)
        .containsEntry("code", "catalog.competition-not-found");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "2021",
        "1-2-3-4-5",
        "01900000-0000-7000-8000-00000000000A",
        "01900000000070008000000000000001"
      })
  void idThatIsNotCanonicalUuidIsAnInvalidRequestNamingTheId(String id)
      throws IOException, InterruptedException {
    HttpResponse<String> response = get(ONE, LIST + "/" + id);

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

  private static Map<String, Object> competitionJson(Competition competition) {
    return Map.of(
        "id", competition.id().toString(), "name", competition.name(), "area", competition.area());
  }
}
