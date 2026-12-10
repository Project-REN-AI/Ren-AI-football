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
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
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

  private static final Duration ANSWER_DEADLINE = Duration.ofSeconds(2);
  private static final String STALL = "3000";
  private static final ExternalReference LIGUE_1_REFERENCE =
      new ExternalReference("football-data", "2015");
  private static final Competition LIGUE_1 =
      new Competition(UUID.fromString("01900000-0000-7000-8000-0000000000b1"), "Ligue 1", "France");
  private static final CatalogRedis REDIS = new CatalogRedis();

  @Container static final GenericContainer<?> CONTAINER = REDIS.container();

  private static LettuceConnectionFactory connections;
  private static StringRedisTemplate operator;

  @LocalServerPort private int port;
  @Autowired private FakeCatalogStore store;

  @DynamicPropertySource
  static void redisOfTheContainer(DynamicPropertyRegistry registry) {
    registry.add("spring.data.redis.host", REDIS::host);
    registry.add("spring.data.redis.port", REDIS::port);
  }

  @BeforeAll
  static void connectTheOperator() {
    connections = REDIS.connections();
    operator = new StringRedisTemplate(connections);
  }

  @AfterAll
  static void disconnectTheOperator() {
    connections.destroy();
  }

  @Test
  void readWhileRedisStallsIsAnsweredFromTheCatalogWithinTheDeadline()
      throws IOException, InterruptedException {
    store.saveCompetition(LIGUE_1, LIGUE_1_REFERENCE);
    var _ = get();
    store.saveCompetition(
        new Competition(LIGUE_1.id(), "Ligue 1 McDonald's", LIGUE_1.area()), LIGUE_1_REFERENCE);
    stallRedis();

    HttpResponse<String> whileStalled =
        await().atMost(ANSWER_DEADLINE).pollDelay(Duration.ZERO).until(this::get, _ -> true);

    assertThat(List.of(whileStalled.statusCode(), whileStalled.body().contains("McDonald's")))
        .containsExactly(200, true);
  }

  private static void stallRedis() {
    var _ =
        operator.execute(
            (RedisCallback<@Nullable Object>)
                connection ->
                    connection.execute(
                        "CLIENT",
                        "PAUSE".getBytes(StandardCharsets.UTF_8),
                        STALL.getBytes(StandardCharsets.UTF_8),
                        "ALL".getBytes(StandardCharsets.UTF_8)));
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
