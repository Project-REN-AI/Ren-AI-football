// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import ai.renai.scout.catalog.support.FootballDataOrgWireMock;
import ai.renai.scout.catalog.support.ManagementPort;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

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
class FootballDataOrgSyncHttpTest {

  static final String API_KEY = "test-key";

  private static final FootballDataOrgWireMock FOOTBALL_DATA = new FootballDataOrgWireMock();

  @Container static final GenericContainer<?> CONTAINER = FOOTBALL_DATA.container();

  @LocalServerPort private int port;
  @LocalManagementPort private int managementPort;

  @DynamicPropertySource
  static void footballData(DynamicPropertyRegistry registry) {
    registry.add("football-data.base-url", () -> FOOTBALL_DATA.baseUrl().toString());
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

    assertThat(competitions()).contains("\"name\":\"Premier League\"", "\"area\":\"England\"");
  }

  private Map<String, Object> syncPremierLeague() throws IOException, InterruptedException {
    FOOTBALL_DATA.reset();
    FOOTBALL_DATA.rejectKeysOtherThan(API_KEY);
    FOOTBALL_DATA.answerCompetition(
        "PL",
        API_KEY,
        200,
        """
        {"area": {"id": 2072, "name": "England"}, "id": 2021, "name": "Premier League", "code": "PL"}
        """,
        Duration.ZERO);
    ManagementPort management = new ManagementPort(managementPort);
    return management.finished(management.startSync());
  }

  private String competitions() throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client
          .send(
              HttpRequest.newBuilder(
                      URI.create("http://localhost:" + port + "/competitions?offset=0&limit=50"))
                  .build(),
              HttpResponse.BodyHandlers.ofString())
          .body();
    }
  }
}
