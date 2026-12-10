// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.STRING;

import ai.renai.scout.catalog.support.FakeCatalogCache;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.autoconfigure.exclude=org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration",
      "management.endpoint.health.validate-group-membership=true",
      "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/catalog",
      "spring.datasource.hikari.connection-timeout=250"
    })
@Import(FakeCatalogCache.class)
class ReadinessWithoutPostgresHttpTest {

  @Autowired private FakeCatalogCache cache;
  @LocalServerPort private int port;

  @BeforeEach
  void forgetCachedReads() {
    cache.clear();
  }

  @Test
  void isNotReadyWhilePostgresIsUnreachable() throws IOException, InterruptedException {
    assertThat(get("/readyz"))
        .returns(503, HttpResponse::statusCode)
        .extracting(HttpResponse::body, STRING)
        .contains("\"status\":\"DOWN\"");
  }

  @Test
  void staysLiveWhilePostgresIsUnreachable() throws IOException, InterruptedException {
    assertThat(get("/livez"))
        .returns(200, HttpResponse::statusCode)
        .extracting(HttpResponse::body, STRING)
        .contains("\"status\":\"UP\"");
  }

  private HttpResponse<String> get(String path) throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }
}
