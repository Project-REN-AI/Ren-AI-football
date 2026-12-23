// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.management;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.CatalogSync;
import ai.renai.scout.catalog.domain.CompetitionCatalog;
import ai.renai.scout.catalog.domain.CompetitionOutcome;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.Match;
import ai.renai.scout.catalog.domain.MatchLinking;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.domain.ProvidedMatch;
import ai.renai.scout.catalog.domain.ProvidedPlayer;
import ai.renai.scout.catalog.domain.ProvidedSeason;
import ai.renai.scout.catalog.domain.ProvidedSquadMembership;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.RawRecordVersion;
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
import ai.renai.scout.catalog.support.FakePause;
import ai.renai.scout.catalog.support.FakeRawRecordSource;
import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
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
  FakePause.class,
  FakeRawRecordSource.class
})
@Execution(ExecutionMode.SAME_THREAD)
class MatchLinkManagementHttpTest {

  private static final String STATSBOMB = "statsbomb";
  private static final String FOOTBALL_DATA = "football-data";
  private static final String READ = "GET";
  private static final String RELINK = "POST";
  private static final String LIST = "/match-links";
  private static final String ONE = "/match-links/{provider}/{match}";
  private static final String RELINKING = "/match-links/{provider}/{match}/relinking";
  private static final String REFERENCES = "/matches/{id}/references/{provider}";
  private static final String THIRD_PLACE_PATH = "/match-links/statsbomb/3869684";
  private static final String STATE = "state";
  private static final String CODE = "code";
  private static final String ITEMS = "items";
  private static final String TOTAL = "total";
  private static final String LINK_NOT_FOUND = "catalog.match-link-not-found";
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final UUID BATCH = UUID.fromString("0c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f");
  private static final UUID LINEUPS = UUID.fromString("3f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b");
  private static final ExternalReference SEASON = new ExternalReference(FOOTBALL_DATA, "1382");
  private static final SourceEdition EDITION =
      new SourceEdition(
          new ExternalReference(STATSBOMB, "43"), new ExternalReference(STATSBOMB, "106"));
  private static final ExternalReference FINAL = new ExternalReference(STATSBOMB, "3869685");
  private static final ExternalReference THIRD_PLACE = new ExternalReference(STATSBOMB, "3869684");
  private static final ProvidedSquadMembership MODRIC =
      new ProvidedSquadMembership(
          new ProvidedPlayer(new ExternalReference(STATSBOMB, "5463"), "Luka Modrić", null, null),
          10,
          null);

  @LocalServerPort private int port;
  @LocalManagementPort private int managementPort;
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
    source.keep(EDITION, THIRD_PLACE, thirdPlaceWith(List.of()));
  }

  @Test
  void listsTheMatchLinksInForceInTheStateAskedFor() throws IOException, InterruptedException {
    syncWorldCup();
    linking.link(batchOf(THIRD_PLACE));
    linking.link(batchOf(FINAL));

    HttpResponse<String> failed = get(managementPort, LIST + "?state=FAILED");
    HttpResponse<String> all = get(managementPort, LIST);

    JsonNode failedPage = JSON.readTree(failed.body());
    assertThat(
            List.of(
                List.of(failed.statusCode(), all.statusCode()),
                failedPage.path(TOTAL).asInt(),
                failedPage.path(ITEMS).path(0).path("match").path("id").asString(),
                failedPage.path(ITEMS).path(0).path(STATE).asString(),
                JSON.readTree(all.body()).path(TOTAL).asInt(),
                CatalogApiContract.violations(READ, LIST, failed),
                CatalogApiContract.violations(READ, LIST, all)))
        .containsExactly(List.of(200, 200), 1, FINAL.id(), "FAILED", 2, List.of(), List.of());
  }

  @Test
  void showsTheMatchLinkInForceOfTheMatchWithTheBatchItLinked()
      throws IOException, InterruptedException {
    linking.link(batchOf(THIRD_PLACE));

    HttpResponse<String> response = get(managementPort, THIRD_PLACE_PATH);

    JsonNode link = JSON.readTree(response.body());
    assertThat(
            List.of(
                response.statusCode(),
                link.path("batch").asString(),
                link.path("match").path("dataProvider").asString(),
                link.path("match").path("id").asString(),
                link.path("edition").path("competition").asString(),
                link.path("edition").path("season").asString(),
                link.path("lineups").path("rawRecord").asString(),
                link.path("lineups").path("version").asInt(),
                link.path(STATE).asString(),
                link.path("reason").asString().startsWith("competition-not-in-catalog: "),
                CatalogApiContract.violations(READ, ONE, response)))
        .containsExactly(
            200,
            BATCH.toString(),
            STATSBOMB,
            THIRD_PLACE.id(),
            "43",
            "106",
            LINEUPS.toString(),
            2,
            "UNLINKED",
            true,
            List.of());
  }

  @Test
  void relinkingLinksTheMatchAgainOnceTheCatalogHasItsCompetition()
      throws IOException, InterruptedException {
    linking.link(batchOf(THIRD_PLACE));
    syncWorldCup();

    HttpResponse<String> relinked = post(managementPort, THIRD_PLACE_PATH + "/relinking");
    HttpResponse<String> inForce = get(managementPort, THIRD_PLACE_PATH);

    JsonNode link = JSON.readTree(relinked.body());
    assertThat(
            List.of(
                relinked.statusCode(),
                link.path(STATE).asString(),
                link.has("reason"),
                link.path("created").size(),
                JSON.readTree(inForce.body()).path("id").asString(),
                CatalogApiContract.violations(RELINK, RELINKING, relinked)))
        .containsExactly(200, "CREATED", false, 3, link.path("id").asString(), List.of());
  }

  @Test
  void matchWithoutMatchLinkIsTheMatchLinkNotFoundProblemToReadAndToRelink()
      throws IOException, InterruptedException {
    HttpResponse<String> read = get(managementPort, "/match-links/statsbomb/1");
    HttpResponse<String> relinked = post(managementPort, "/match-links/statsbomb/1/relinking");

    assertThat(
            List.of(
                List.of(read.statusCode(), relinked.statusCode()),
                JSON.readTree(read.body()).path(CODE).asString(),
                JSON.readTree(relinked.body()).path(CODE).asString(),
                links.all(),
                CatalogApiContract.violations(READ, ONE, read),
                CatalogApiContract.violations(RELINK, RELINKING, relinked)))
        .containsExactly(
            List.of(404, 404), LINK_NOT_FOUND, LINK_NOT_FOUND, List.of(), List.of(), List.of());
  }

  @Test
  void stateOutsideTheMatchLinkStatesIsTheInvalidRequestProblem()
      throws IOException, InterruptedException {
    HttpResponse<String> response = get(managementPort, LIST + "?state=linked");

    JsonNode problem = JSON.readTree(response.body());
    assertThat(
            List.of(
                response.statusCode(),
                problem.path(CODE).asString(),
                problem.path("errors").path(0).path("parameter").asString(),
                CatalogApiContract.violations(READ, LIST, response)))
        .containsExactly(400, "common.invalid-request", STATE, List.of());
  }

  @Test
  void givesTheIdsOfTheMatchItsTeamsAndItsPlayersInTheDataProvider()
      throws IOException, InterruptedException {
    syncWorldCup();
    source.keep(EDITION, THIRD_PLACE, thirdPlaceWith(List.of(MODRIC)));
    linking.link(batchOf(THIRD_PLACE));
    Match match = store.matchReferencedBy(THIRD_PLACE).orElseThrow();
    UUID modric = store.playerReferencedBy(MODRIC.player().reference()).orElseThrow().id();

    HttpResponse<String> response = get(managementPort, referencesPath(match.id()));

    assertThat(
            List.of(
                response.statusCode(),
                JSON.readTree(response.body()),
                CatalogApiContract.violations(READ, REFERENCES, response)))
        .containsExactly(
            200,
            JSON.readTree(
                """
                {
                  "dataProvider": "statsbomb",
                  "match": {"id": "%s", "externalId": "3869684"},
                  "homeTeam": {"id": "%s", "externalId": "785"},
                  "awayTeam": {"id": "%s", "externalId": "788"},
                  "players": [{"id": "%s", "externalId": "5463"}]
                }
                """
                    .formatted(match.id(), match.homeTeam(), match.awayTeam(), modric)),
            List.of());
  }

  @Test
  void matchWithoutMatchLinkOfTheDataProviderIsTheMatchLinkNotFoundProblem()
      throws IOException, InterruptedException {
    syncWorldCup();
    UUID unlinked =
        store.matchReferencedBy(new ExternalReference(FOOTBALL_DATA, "391881")).orElseThrow().id();

    assertThat(problemOf(get(managementPort, referencesPath(unlinked))))
        .containsExactly(404, LINK_NOT_FOUND, List.of());
  }

  @Test
  void referencesOfMatchTheCatalogLacksIsTheMatchNotFoundProblem()
      throws IOException, InterruptedException {
    assertThat(problemOf(get(managementPort, referencesPath(BATCH))))
        .containsExactly(404, "catalog.match-not-found", List.of());
  }

  @Test
  void referencesOfAnIdThatIsNotCanonicalUuidIsTheInvalidRequestProblem()
      throws IOException, InterruptedException {
    assertThat(problemOf(get(managementPort, "/matches/3869684/references/statsbomb")))
        .containsExactly(400, "common.invalid-request", List.of());
  }

  @Test
  void referencesAreNotOnThePublicPort() throws IOException, InterruptedException {
    syncWorldCup();
    linking.link(batchOf(THIRD_PLACE));
    UUID match = store.matchReferencedBy(THIRD_PLACE).orElseThrow().id();

    HttpResponse<String> response = get(port, referencesPath(match));

    assertThat(List.of(response.statusCode(), JSON.readTree(response.body()).path(CODE).asString()))
        .containsExactly(404, "common.not-found");
  }

  @Test
  void matchLinksAreNotOnThePublicPort() throws IOException, InterruptedException {
    linking.link(batchOf(THIRD_PLACE));

    HttpResponse<String> response = get(port, THIRD_PLACE_PATH);

    assertThat(List.of(response.statusCode(), JSON.readTree(response.body()).path(CODE).asString()))
        .containsExactly(404, "common.not-found");
  }

  private static List<Object> problemOf(HttpResponse<String> response) {
    return List.of(
        response.statusCode(),
        JSON.readTree(response.body()).path(CODE).asString(),
        CatalogApiContract.violations(READ, REFERENCES, response));
  }

  private static String referencesPath(UUID match) {
    return "/matches/" + match + "/references/statsbomb";
  }

  private static RawMatch thirdPlaceWith(List<ProvidedSquadMembership> homeSquad) {
    return new RawMatch(
        LocalDate.parse("2022-12-17"),
        Instant.parse("2022-12-17T15:00:00Z"),
        new ProvidedTeam(new ExternalReference(STATSBOMB, "785"), "Croatia"),
        new ProvidedTeam(new ExternalReference(STATSBOMB, "788"), "Morocco"),
        LocalDate.parse("2022-11-20"),
        LocalDate.parse("2022-12-18"),
        homeSquad,
        List.of());
  }

  private void syncWorldCup() {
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
  }

  private static IngestionBatchIngested batchOf(ExternalReference match) {
    return new IngestionBatchIngested(
        BATCH, match, EDITION, new RawRecordVersion(LINEUPS, BigInteger.TWO));
  }

  private static HttpResponse<String> get(int port, String path)
      throws IOException, InterruptedException {
    return send(port, path, HttpRequest.newBuilder());
  }

  private static HttpResponse<String> post(int port, String path)
      throws IOException, InterruptedException {
    return send(port, path, HttpRequest.newBuilder().POST(HttpRequest.BodyPublishers.noBody()));
  }

  private static HttpResponse<String> send(int port, String path, HttpRequest.Builder request)
      throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          request.uri(URI.create("http://localhost:" + port + path)).build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }
}
