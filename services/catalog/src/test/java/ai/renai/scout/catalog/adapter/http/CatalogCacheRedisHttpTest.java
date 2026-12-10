// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.support.CatalogRedis;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Tag("integration")
@Testcontainers
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({
  FakeCatalogStore.class,
  FakeCatalogSyncStore.class,
  FakeClock.class,
  FakeIdGenerator.class
})
@DirtiesContext
class CatalogCacheRedisHttpTest {

  private static final Duration ANSWER_DEADLINE = Duration.ofSeconds(5);
  private static final Competition LIGUE_1 =
      new Competition(UUID.fromString("01900000-0000-7000-8000-0000000000b1"), "Ligue 1", "France");
  private static final CatalogRedis REDIS = new CatalogRedis();

  @Container static final GenericContainer<?> CONTAINER = REDIS.container();

  @LocalServerPort private int port;
  @Autowired private FakeCatalogStore store;

  @DynamicPropertySource
  static void redisOfTheContainer(DynamicPropertyRegistry registry) {
    registry.add("spring.data.redis.host", REDIS::host);
    registry.add("spring.data.redis.port", REDIS::port);
  }

  @Test
  void readAfterRedisGoesDownIsAnsweredFromTheCatalogWithinTheDeadline()
      throws IOException, InterruptedException {
    store.saveCompetition(LIGUE_1, new ExternalReference("football-data", "2015"));
    HttpResponse<String> cached = get();
    CONTAINER.stop();

    HttpResponse<String> withoutRedis =
        await().atMost(ANSWER_DEADLINE).pollDelay(Duration.ZERO).until(this::get, _ -> true);

    assertThat(List.of(cached.statusCode(), withoutRedis.statusCode(), withoutRedis.body()))
        .containsExactly(200, 200, cached.body());
  }

  private HttpResponse<String> get() throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(
                  URI.create("http://localhost:" + port + "/competitions/" + LIGUE_1.id()))
              .build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }
}
