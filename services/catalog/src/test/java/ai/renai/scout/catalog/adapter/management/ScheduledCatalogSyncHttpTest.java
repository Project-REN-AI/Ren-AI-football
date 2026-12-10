// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.support.CatalogApiContract;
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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.context.annotation.Import;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "catalog-sync.competitions=PL",
      "catalog-sync.daily-at=06:45",
      "catalog-sync.check-interval=PT0.05S"
    })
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
class ScheduledCatalogSyncHttpTest {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  @Autowired private FakeCatalogCache cache;
  @LocalManagementPort private int managementPort;

  @Autowired private FakeClock clock;
  @Autowired private FakeDataProvider dataProvider;

  @BeforeEach
  void forgetCachedReads() {
    cache.clear();
  }

  @Test
  void syncRunsByItselfWhenTheClockReachesTheConfiguredDailyTime()
      throws IOException, InterruptedException {
    dataProvider.provide(
        "PL",
        new ProvidedCompetition(
            new ExternalReference("football-data", "2021"),
            "Premier League",
            "England",
            List.of(),
            List.of()));
    clock.advance(Duration.ofHours(6).plusMinutes(44));
    int beforeTheTime = latest().statusCode();

    clock.advance(Duration.ofMinutes(1));

    assertThat(
            List.of(
                beforeTheTime,
                await()
                    .atMost(Duration.ofSeconds(10))
                    .until(() -> body(latest()), sync -> sync.containsKey("finishedAt"))))
        .containsExactly(
            404,
            Map.of(
                "id",
                "01900000-0000-7000-8000-000000000001",
                "trigger",
                "SCHEDULED",
                "startedAt",
                "2026-01-01T06:45:00Z",
                "finishedAt",
                "2026-01-01T06:45:00Z",
                "outcomes",
                List.of(Map.of("competition", "PL", "status", "SYNCED"))));
  }

  private HttpResponse<String> latest() throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpResponse<String> response =
          client.send(
              HttpRequest.newBuilder(
                      URI.create("http://localhost:" + managementPort + "/sync/latest"))
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertThat(CatalogApiContract.violations("GET", "/sync/latest", response))
          .as("GET /sync/latest keeps contracts/catalog/openapi.yaml")
          .isEmpty();
      return response;
    }
  }

  private static Map<String, Object> body(HttpResponse<String> response) {
    return MAPPER.readValue(response.body(), new TypeReference<>() {});
  }
}
