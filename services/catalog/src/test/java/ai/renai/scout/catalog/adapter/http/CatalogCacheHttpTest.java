// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.MatchResult;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.domain.ProvidedMatch;
import ai.renai.scout.catalog.domain.ProvidedSeason;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.support.CatalogApiContract;
import ai.renai.scout.catalog.support.CatalogSyncManagement;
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
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "catalog-sync.competitions=PL")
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
class CatalogCacheHttpTest {

  private static final String PL = "PL";
  private static final String FOOTBALL_DATA = "football-data";
  private static final String ID = "id";
  private static final String NAME = "name";
  private static final String ONE_COMPETITION = "/competitions/{id}";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final ExternalReference PREMIER_LEAGUE =
      new ExternalReference(FOOTBALL_DATA, "2021");
  private static final ExternalReference SEASON_2025 = new ExternalReference(FOOTBALL_DATA, "2403");
  private static final String COMPETITIONS = "/competitions/";
  private static final String SEASONS = "/seasons/";
  private static final ExternalReference LA_LIGA_REFERENCE =
      new ExternalReference(FOOTBALL_DATA, "2019");
  private static final Competition LA_LIGA =
      new Competition(UUID.fromString("01900000-0000-7000-8000-0000000000a1"), "La Liga", "Spain");

  @LocalServerPort private int port;
  @LocalManagementPort private int managementPort;

  @Autowired private FakeCatalogCache cache;
  @Autowired private FakeCatalogLock lock;
  @Autowired private FakeCatalogStore store;
  @Autowired private FakeCatalogSyncStore syncs;
  @Autowired private FakeClock clock;
  @Autowired private FakeDataProvider dataProvider;

  @BeforeEach
  void startEmpty() {
    cache.clear();
    lock.clear();
    store.clear();
    syncs.clear();
    dataProvider.clear();
  }

  @Test
  void readAfterTheSyncShowsTheNewResultAndUpdateDespiteTheCache()
      throws IOException, InterruptedException {
    dataProvider.provide(PL, premierLeague(MatchStatus.SCHEDULED, null));
    sync();
    String competition = String.valueOf(items("/competitions").getFirst().get(ID));
    String season =
        String.valueOf(items(COMPETITIONS + competition + "/seasons").getFirst().get(ID));
    String match = String.valueOf(items(SEASONS + season + "/matches").getFirst().get(ID));
    get("/matches/" + match);
    get(SEASONS + season);
    dataProvider.provide(
        PL,
        premierLeague(
            MatchStatus.FINISHED, new MatchResult(new MatchResult.Goals(4, 2), null, null)));
    clock.advance(Duration.ofHours(1));
    Instant secondSync = clock.now();

    sync();

    assertThat(
            List.of(
                body(get("/matches/" + match)).get("result"),
                items(SEASONS + season + "/matches").getFirst().get("result"),
                body(get(SEASONS + season)).get("updatedAt"),
                items(COMPETITIONS + competition + "/seasons").getFirst().get("updatedAt")))
        .containsExactly(
            Map.of("regularTime", Map.of("home", 4, "away", 2)),
            Map.of("regularTime", Map.of("home", 4, "away", 2)),
            secondSync.toString(),
            secondSync.toString());
  }

  @Test
  void secondReadIsAnsweredFromTheCacheAsTheContractDescribesIt()
      throws IOException, InterruptedException {
    store.saveCompetition(LA_LIGA, LA_LIGA_REFERENCE);
    get(COMPETITIONS + LA_LIGA.id());
    renameTheSpanishLeagueBehindTheCache();

    HttpResponse<String> cached = get(COMPETITIONS + LA_LIGA.id());

    assertThat(
            List.of(
                CatalogApiContract.violations("GET", ONE_COMPETITION, cached),
                body(cached).get(NAME)))
        .containsExactly(List.of(), LA_LIGA.name());
  }

  @Test
  void readWithTheCacheUnreachableIsAnsweredFromTheCatalog()
      throws IOException, InterruptedException {
    cache.breakDown();
    store.saveCompetition(LA_LIGA, LA_LIGA_REFERENCE);
    get(COMPETITIONS + LA_LIGA.id());
    renameTheSpanishLeagueBehindTheCache();

    assertThat(body(get(COMPETITIONS + LA_LIGA.id()))).containsEntry(NAME, "LaLiga EA Sports");
  }

  @Test
  void parametersInAnotherOrderReadTheSameCachedPage() throws IOException, InterruptedException {
    store.saveCompetition(LA_LIGA, LA_LIGA_REFERENCE);
    get("/competitions?offset=0&limit=1");
    renameTheSpanishLeagueBehindTheCache();

    assertThat(items("/competitions?limit=1&offset=0").getFirst()).containsEntry(NAME, "La Liga");
  }

  @Test
  void problemIsNotCached() throws IOException, InterruptedException {
    get(COMPETITIONS + LA_LIGA.id());
    store.saveCompetition(LA_LIGA, LA_LIGA_REFERENCE);

    assertThat(get(COMPETITIONS + LA_LIGA.id()).statusCode()).isEqualTo(200);
  }

  @Test
  void pathOutsideTheReadsOfOneEntityIsNotCached() throws IOException, InterruptedException {
    List<Integer> statuses =
        List.of(
            get("/competitions/not-a-uuid").statusCode(),
            get(COMPETITIONS + LA_LIGA.id().toString().toUpperCase(Locale.ROOT)).statusCode(),
            get("/seasons").statusCode(),
            get("/competitions?unknown=1").statusCode());

    assertThat(List.of(statuses, cache.size())).containsExactly(List.of(400, 400, 404, 200), 0);
  }

  private void renameTheSpanishLeagueBehindTheCache() {
    store.saveCompetition(
        new Competition(LA_LIGA.id(), "LaLiga EA Sports", LA_LIGA.area()), LA_LIGA_REFERENCE);
  }

  private void sync() {
    CatalogSyncManagement management = new CatalogSyncManagement(managementPort);
    management.finished(management.startSync());
    await().atMost(Duration.ofSeconds(10)).until(() -> !lock.held());
  }

  private static ProvidedCompetition premierLeague(
      MatchStatus status, @Nullable MatchResult result) {
    return new ProvidedCompetition(
        PREMIER_LEAGUE,
        "Premier League",
        "England",
        List.of(
            new ProvidedSeason(
                SEASON_2025, LocalDate.parse("2025-08-15"), LocalDate.parse("2026-05-24"))),
        List.of(
            new ProvidedMatch(
                new ExternalReference(FOOTBALL_DATA, "537785"),
                SEASON_2025,
                new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "57"), "Arsenal FC"),
                new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "61"), "Chelsea FC"),
                Instant.parse("2025-08-15T19:00:00Z"),
                status,
                result)));
  }

  private HttpResponse<String> get(String pathAndQuery) throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery)).build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }

  private List<Map<String, Object>> items(String pathAndQuery)
      throws IOException, InterruptedException {
    return MAPPER.readValue(get(pathAndQuery).body(), new TypeReference<PageBody>() {}).items();
  }

  private static Map<String, Object> body(HttpResponse<String> response) {
    return MAPPER.readValue(response.body(), new TypeReference<>() {});
  }

  private record PageBody(List<Map<String, Object>> items) {}
}
