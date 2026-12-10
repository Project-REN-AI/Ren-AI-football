// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.support.CatalogApiContract;
import ai.renai.scout.catalog.support.CatalogPostgres;
import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeCatalogLock;
import ai.renai.scout.catalog.support.FakeDataProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Tag("integration")
@Testcontainers
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "catalog-sync.competitions=PL")
@Import({FakeCatalogCache.class, FakeCatalogLock.class, FakeDataProvider.class})
class CatalogSyncPostgresHttpTest {

  private static final CatalogPostgres POSTGRES = new CatalogPostgres();

  @Container static final PostgreSQLContainer CONTAINER = POSTGRES.container();

  @Autowired private FakeCatalogCache cache;
  @LocalServerPort private int port;
  @LocalManagementPort private int managementPort;

  @Autowired private FakeDataProvider dataProvider;

  @DynamicPropertySource
  static void connectToTheCatalogDatabase(DynamicPropertyRegistry properties) {
    properties.add("spring.autoconfigure.exclude", () -> "");
    properties.add("management.endpoint.health.validate-group-membership", () -> "true");
    properties.add("spring.datasource.url", () -> POSTGRES.jdbcUrl(CatalogPostgres.ROLE));
    properties.add("spring.datasource.username", () -> CatalogPostgres.ROLE);
  }

  @BeforeEach
  void forgetCachedReads() {
    cache.clear();
  }

  @Test
  void syncKeptInTheMigratedDatabaseBringsTheCompetitionIntoThePublicApi()
      throws IOException, InterruptedException {
    dataProvider.provide(
        "PL",
        new ProvidedCompetition(
            new ExternalReference("football-data", "2021"),
            "Premier League",
            "England",
            List.of(),
            List.of()));

    HttpResponse<String> started =
        send(managementPort, "/sync", HttpRequest.BodyPublishers.noBody(), "POST");
    HttpResponse<String> latest =
        await()
            .atMost(Duration.ofSeconds(10))
            .until(
                () ->
                    send(
                        managementPort, "/sync/latest", HttpRequest.BodyPublishers.noBody(), "GET"),
                response -> response.body().contains("finishedAt"));

    assertThat(
            List.of(
                started.statusCode(),
                CatalogApiContract.violations("POST", "/sync", started),
                CatalogApiContract.violations("GET", "/sync/latest", latest),
                send(port, "/competitions", HttpRequest.BodyPublishers.noBody(), "GET")
                    .body()
                    .contains("\"name\":\"Premier League\"")))
        .containsExactly(202, List.of(), List.of(), true);
  }

  private static HttpResponse<String> send(
      int port, String path, HttpRequest.BodyPublisher body, String method)
      throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
              .method(method, body)
              .build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }
}
