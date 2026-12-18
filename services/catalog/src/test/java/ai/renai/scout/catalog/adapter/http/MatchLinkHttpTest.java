// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.CatalogSync;
import ai.renai.scout.catalog.domain.CompetitionCatalog;
import ai.renai.scout.catalog.domain.CompetitionOutcome;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.MatchLinkState;
import ai.renai.scout.catalog.domain.MatchLinking;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.domain.ProvidedMatch;
import ai.renai.scout.catalog.domain.ProvidedSeason;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.SourceEdition;
import ai.renai.scout.catalog.domain.SyncTrigger;
import ai.renai.scout.catalog.support.CatalogApiContract;
import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeCatalogLock;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import ai.renai.scout.catalog.support.FakeMatchLinkStore;
import ai.renai.scout.catalog.support.FakeRawRecordSource;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "ingestion.api.base-url=http://127.0.0.1:9",
      "match-link.editions[0].statsbomb-competition=43",
      "match-link.editions[0].statsbomb-season=106",
      "match-link.editions[0].competition=WC",
      "match-link.editions[0].year=2022"
    })
@Import({
  FakeCatalogCache.class,
  FakeCatalogLock.class,
  FakeCatalogStore.class,
  FakeCatalogSyncStore.class,
  FakeClock.class,
  FakeIdGenerator.class,
  FakeMatchLinkStore.class,
  FakeRawRecordSource.class
})
@Execution(ExecutionMode.SAME_THREAD)
class MatchLinkHttpTest {

  private static final String FOOTBALL_DATA = "football-data";
  private static final String STATSBOMB = "statsbomb";
  private static final String MATCHES = "/seasons/{id}/matches";
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final ExternalReference SEASON = new ExternalReference(FOOTBALL_DATA, "1382");
  private static final SourceEdition EDITION =
      new SourceEdition(
          new ExternalReference(STATSBOMB, "43"), new ExternalReference(STATSBOMB, "106"));
  private static final ExternalReference THIRD_PLACE = new ExternalReference(STATSBOMB, "3869684");

  @LocalServerPort private int port;
  @Autowired private FakeCatalogCache cache;
  @Autowired private FakeCatalogLock lock;
  @Autowired private FakeCatalogStore store;
  @Autowired private FakeCatalogSyncStore syncs;
  @Autowired private FakeMatchLinkStore links;
  @Autowired private FakeRawRecordSource source;
  @Autowired private CompetitionCatalog catalog;
  @Autowired private MatchLinking linking;

  @BeforeEach
  void startEmpty() {
    cache.clear();
    lock.clear();
    store.clear();
    syncs.clear();
    links.clear();
    source.clear();
  }

  @Test
  void readAfterTheLinkShowsTheCreatedMatchWhileCatalogSyncHoldsTheLock()
      throws IOException, InterruptedException {
    UUID season = syncWorldCup();
    source.keep(
        EDITION,
        THIRD_PLACE,
        new RawMatch(
            LocalDate.parse("2022-12-17"),
            Instant.parse("2022-12-17T15:00:00Z"),
            new ProvidedTeam(new ExternalReference(STATSBOMB, "785"), "Croatia"),
            new ProvidedTeam(new ExternalReference(STATSBOMB, "788"), "Morocco"),
            LocalDate.parse("2022-11-20"),
            LocalDate.parse("2022-12-18")));
    UUID sync = UUID.fromString("01900000-0000-7000-8000-0000000000f1");
    boolean acquired = lock.acquire(sync);
    HttpResponse<String> before = get("/seasons/" + season + "/matches");
    int cachedBefore = cache.size();

    MatchLinkState state =
        linking
            .link(
                new IngestionBatchIngested(
                    UUID.fromString("0c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f"), THIRD_PLACE, EDITION))
            .state();

    HttpResponse<String> after = get("/seasons/" + season + "/matches");
    assertThat(
            List.of(
                acquired,
                cachedBefore > 0,
                state,
                homeTeams(before),
                homeTeams(after),
                CatalogApiContract.violations("GET", MATCHES, after),
                lock.held()))
        .containsExactly(
            true,
            true,
            MatchLinkState.CREATED,
            List.of("Argentina"),
            List.of("Croatia", "Argentina"),
            List.of(),
            true);
  }

  private UUID syncWorldCup() {
    UUID worldCup =
        catalog
            .record(
                new ProvidedCompetition(
                    new ExternalReference(FOOTBALL_DATA, "2000"),
                    "FIFA World Cup",
                    "World",
                    List.of(
                        new ProvidedSeason(
                            SEASON, LocalDate.parse("2022-11-20"), LocalDate.parse("2022-12-18"))),
                    List.of(
                        new ProvidedMatch(
                            new ExternalReference(FOOTBALL_DATA, "391881"),
                            SEASON,
                            new ProvidedTeam(
                                new ExternalReference(FOOTBALL_DATA, "762"), "Argentina"),
                            new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "773"), "France"),
                            Instant.parse("2022-12-18T15:00:00Z"),
                            MatchStatus.FINISHED,
                            null))))
            .id();
    Instant now = Instant.parse("2026-12-18T10:00:00Z");
    syncs.save(
        new CatalogSync(
            UUID.fromString("01900000-0000-7000-8000-0000000000e1"),
            SyncTrigger.MANUAL,
            now,
            now,
            List.of("WC"),
            List.of(CompetitionOutcome.synced("WC", worldCup))));
    return store.seasonReferencedBy(SEASON).orElseThrow().id();
  }

  private static List<String> homeTeams(HttpResponse<String> response) {
    JsonNode page = JSON.readTree(response.body());
    return StreamSupport.stream(page.path("items").spliterator(), false)
        .map(match -> match.path("homeTeam").path("name").asString())
        .toList();
  }

  private HttpResponse<String> get(String path) throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }
}
