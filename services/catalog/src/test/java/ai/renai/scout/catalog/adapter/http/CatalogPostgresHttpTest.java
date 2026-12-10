// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.STRING;

import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.support.CatalogApiContract;
import ai.renai.scout.catalog.support.CatalogPostgres;
import ai.renai.scout.catalog.support.FakeCatalogCache;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Tag("integration")
@Testcontainers
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(FakeCatalogCache.class)
class CatalogPostgresHttpTest {

  private static final CatalogPostgres POSTGRES = new CatalogPostgres();

  @Container static final PostgreSQLContainer CONTAINER = POSTGRES.container();

  @Autowired private FakeCatalogCache cache;
  @LocalServerPort private int port;

  @Autowired private CatalogStore store;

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
  void isReadyWhenPostgresIsReachable() throws IOException, InterruptedException {
    assertThat(get("/readyz"))
        .returns(200, HttpResponse::statusCode)
        .extracting(HttpResponse::body, STRING)
        .contains("\"status\":\"UP\"");
  }

  @Test
  void servesTheCompetitionKeptInTheMigratedCatalogDatabase()
      throws IOException, InterruptedException {
    Competition worldCup =
        new Competition(
            UUID.fromString("01900000-0000-7000-8000-0000000000c1"), "FIFA World Cup", "World");
    store.saveCompetition(worldCup, new ExternalReference("football-data", "2000"));

    HttpResponse<String> response = get("/competitions/" + worldCup.id());

    assertThat(response)
        .returns(200, HttpResponse::statusCode)
        .returns(List.of(), r -> CatalogApiContract.violations("GET", "/competitions/{id}", r))
        .extracting(HttpResponse::body, STRING)
        .contains("\"name\":\"FIFA World Cup\"");
  }

  private HttpResponse<String> get(String path) throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }
}
