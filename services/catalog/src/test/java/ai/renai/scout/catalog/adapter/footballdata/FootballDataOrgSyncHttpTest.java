// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.support.CatalogRedis;
import ai.renai.scout.catalog.support.CatalogSyncManagement;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import ai.renai.scout.catalog.support.FootballDataOrgWireMock;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Tag("integration")
@Testcontainers
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "catalog-sync.competitions=PL",
      "FOOTBALL_DATA_API_KEY=" + FootballDataOrgSyncHttpTest.API_KEY
    })
@Import({
  FakeCatalogStore.class,
  FakeCatalogSyncStore.class,
  FakeClock.class,
  FakeIdGenerator.class
})
@Execution(ExecutionMode.SAME_THREAD)
@DirtiesContext
class FootballDataOrgSyncHttpTest {

  static final String API_KEY = "test-key";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private static final FootballDataOrgWireMock FOOTBALL_DATA = new FootballDataOrgWireMock();

  private static final CatalogRedis REDIS = new CatalogRedis();

  @Container static final GenericContainer<?> CONTAINER = FOOTBALL_DATA.container();

  @Container static final GenericContainer<?> REDIS_CONTAINER = REDIS.container();

  @LocalServerPort private int port;
  @LocalManagementPort private int managementPort;

  @DynamicPropertySource
  static void footballData(DynamicPropertyRegistry registry) {
    registry.add("football-data.base-url", () -> FOOTBALL_DATA.baseUrl().toString());
    registry.add("spring.data.redis.host", REDIS::host);
    registry.add("spring.data.redis.port", REDIS::port);
  }

  @Test
  void syncOfTheCompetitionThatFootballDataOrgDescribesWithTheKeyIsSynced()
      throws IOException, InterruptedException {
    assertThat(syncPremierLeague().get("outcomes"))
        .isEqualTo(List.of(Map.of("competition", "PL", "status", "SYNCED")));
  }

  @Test
  void syncBringsTheCompetitionThatFootballDataOrgDescribesIntoThePublicApi()
      throws IOException, InterruptedException {
    syncPremierLeague();

    assertThat(competitions())
        .singleElement()
        .satisfies(competition ->
            assertThat(competition)
                .containsEntry("name", "Premier League")
                .containsEntry("area", "England"));
  }

  @Test
  void syncBringsTheSeasonAndTheMatchesThatFootballDataOrgDescribesIntoThePublicApi()
      throws IOException, InterruptedException {
    syncPremierLeague();
    String competition = String.valueOf(competitions().getFirst().get("id"));

    List<Map<String, Object>> seasons = items("/competitions/" + competition + "/seasons");
    List<Map<String, Object>> matches =
        items("/seasons/" + seasons.getFirst().get("id") + "/matches");

    assertThat(List.of(seasons.getFirst().get("label"), matches.getFirst().get("result")))
        .containsExactly("2025/26", Map.of("regularTime", Map.of("home", 4, "away", 2)));
  }

  private Map<String, Object> syncPremierLeague() throws IOException, InterruptedException {
    FOOTBALL_DATA.reset();
    FOOTBALL_DATA.rejectKeysOtherThan(API_KEY);
    FOOTBALL_DATA.answerCompetition(
        "PL",
        API_KEY,
        200,
        """
        {"area": {"id": 2072, "name": "England"}, "id": 2021, "name": "Premier League", "code": "PL",
         "seasons": [{"id": 2403, "startDate": "2025-08-15", "endDate": "2026-05-24"}]}
        """,
        Duration.ZERO);
    FOOTBALL_DATA.answerMatches(
        "PL",
        API_KEY,
        200,
        """
        {"matches": [{"id": 537785, "season": {"id": 2403}, "utcDate": "2025-08-15T19:00:00Z",
          "status": "FINISHED", "homeTeam": {"id": 57, "name": "Arsenal FC"},
          "awayTeam": {"id": 61, "name": "Chelsea FC"},
          "score": {"duration": "REGULAR", "fullTime": {"home": 4, "away": 2}}}]}
        """);
    CatalogSyncManagement management = new CatalogSyncManagement(managementPort);
    return management.finished(management.startSync());
  }

  private List<Map<String, Object>> competitions() throws IOException, InterruptedException {
    return items("/competitions?offset=0&limit=50");
  }

  private List<Map<String, Object>> items(String path) throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      String page =
          client
              .send(
                  HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                  HttpResponse.BodyHandlers.ofString())
              .body();
      return MAPPER.readValue(page, new TypeReference<PageBody>() {}).items();
    }
  }

  private record PageBody(List<Map<String, Object>> items) {}
}
