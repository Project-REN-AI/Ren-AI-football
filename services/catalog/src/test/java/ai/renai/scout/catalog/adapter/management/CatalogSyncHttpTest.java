// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.MatchResult;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.domain.ProvidedMatch;
import ai.renai.scout.catalog.domain.ProvidedSeason;
import ai.renai.scout.catalog.domain.ProvidedTeam;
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
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
    properties = "catalog-sync.competitions=PL,BL1")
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
class CatalogSyncHttpTest {

  private static final String PL = "PL";
  private static final String FOOTBALL_DATA = "football-data";
  private static final String SYNC_PL = "/sync?competition=PL";
  private static final String BL1 = "BL1";
  private static final String SYNC = "/sync";
  private static final String ONE = "/sync/{id}";
  private static final String LATEST = "/sync/latest";
  private static final String STATUS = "status";
  private static final String COMPETITION = "competition";
  private static final String CODE = "code";
  private static final String FINISHED_AT = "finishedAt";
  private static final String OUTCOMES = "outcomes";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final ProvidedCompetition PREMIER_LEAGUE =
      new ProvidedCompetition(
          new ExternalReference(FOOTBALL_DATA, "2021"),
          "Premier League",
          "England",
          List.of(),
          List.of());
  private static final ProvidedCompetition BUNDESLIGA =
      new ProvidedCompetition(
          new ExternalReference(FOOTBALL_DATA, "2002"),
          "Bundesliga",
          "Germany",
          List.of(),
          List.of());

  private static final ExternalReference SEASON_2025 = new ExternalReference(FOOTBALL_DATA, "2403");
  private static final ProvidedMatch FINISHED_MATCH =
      match(
          "537785", MatchStatus.FINISHED, new MatchResult(new MatchResult.Goals(4, 2), null, null));
  private static final ProvidedMatch SCHEDULED_MATCH = match("537788", MatchStatus.SCHEDULED, null);

  @Autowired private FakeCatalogCache cache;
  @LocalServerPort private int port;
  @LocalManagementPort private int managementPort;

  @Autowired private FakeCatalogStore catalog;
  @Autowired private FakeCatalogSyncStore syncs;
  @Autowired private FakeDataProvider dataProvider;
  @Autowired private FakeCatalogLock lock;

  @BeforeEach
  void startEmpty() {
    cache.clear();
    lock.clear();
    catalog.clear();
    syncs.clear();
    dataProvider.clear();
  }

  @Test
  void postingSyncAnswersAcceptedWithItsIdAndLocation() throws IOException, InterruptedException {
    HttpResponse<String> response = post(SYNC);

    String id = syncId(response);
    assertThat(response)
        .returns(202, HttpResponse::statusCode)
        .returns(Optional.of("/sync/" + id), r -> r.headers().firstValue("Location"));
    finished(id);
  }

  @Test
  void syncBringsTheCompetitionsOfTheDataProviderIntoThePublicApi()
      throws IOException, InterruptedException {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    dataProvider.provide(BL1, BUNDESLIGA);

    finished(syncId(post(SYNC)));

    assertThat(body(publicGet("/competitions")))
        .containsEntry("total", 2)
        .extracting(page -> String.valueOf(page.get("items")))
        .asString()
        .contains("name=Bundesliga", "name=Premier League");
  }

  @Test
  void syncRecordsTriggerStartEndAndTheOutcomeOfEachCompetition()
      throws IOException, InterruptedException {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    dataProvider.makeFail(BL1, "missing-credentials");

    String id = syncId(post(SYNC));

    assertThat(finished(id))
        .isEqualTo(
            Map.of(
                "id",
                id,
                "trigger",
                "MANUAL",
                "startedAt",
                "2026-01-01T00:00:00Z",
                FINISHED_AT,
                "2026-01-01T00:00:00Z",
                OUTCOMES,
                List.of(
                    Map.of(COMPETITION, PL, STATUS, "SYNCED"),
                    Map.of(COMPETITION, BL1, STATUS, "FAILED", "failure", "missing-credentials"))));
  }

  @Test
  void syncOfOneCompetitionCoversOnlyThatCompetition() throws IOException, InterruptedException {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    dataProvider.provide(BL1, BUNDESLIGA);

    String id = syncId(post(SYNC + "?competition=BL1"));

    assertThat(finished(id))
        .containsEntry(OUTCOMES, List.of(Map.of(COMPETITION, BL1, STATUS, "SYNCED")));
  }

  @Test
  void competitionOutsideTheConfigurationIsTheUnknownCompetitionProblem()
      throws IOException, InterruptedException {
    HttpResponse<String> response = post(SYNC + "?competition=SA");

    assertThat(body(response))
        .containsEntry(STATUS, 422)
        .containsEntry(CODE, "catalog.unknown-competition");
  }

  @Test
  void syncWhileAnotherHoldsTheLockIsTheSyncInProgressProblemAndRecordsNothing()
      throws IOException, InterruptedException {
    lock.acquire(UUID.fromString("01900000-0000-7000-8000-0000000000ff"));

    HttpResponse<String> response = post(SYNC);

    assertThat(List.of(body(response), body(get(LATEST, LATEST))))
        .extracting(problem -> problem.get(STATUS), problem -> problem.get(CODE))
        .containsExactly(
            tuple(409, "catalog.sync-in-progress"), tuple(404, "catalog.sync-not-found"));
  }

  @Test
  void emptyCompetitionIsAnInvalidRequestNamingIt() throws IOException, InterruptedException {
    assertThat(body(post(SYNC + "?competition=")))
        .containsEntry(STATUS, 400)
        .containsEntry(
            "errors",
            List.of(
                Map.of(
                    "parameter",
                    COMPETITION,
                    "detail",
                    "The value is outside the range the parameter accepts.")));
  }

  @Test
  void postingSyncWithTheCircuitOpenIsTheDependencyUnavailableProblem()
      throws IOException, InterruptedException {
    dataProvider.openCircuit();

    assertThat(body(post(SYNC)))
        .containsEntry(STATUS, 503)
        .containsEntry(CODE, "common.dependency-unavailable");
  }

  @Test
  void circuitThatOpensDuringTheSyncRecordsTheRemainingCompetitionsCircuitOpen()
      throws IOException, InterruptedException {
    dataProvider.provide(PL, PREMIER_LEAGUE);
    dataProvider.provide(BL1, BUNDESLIGA);
    dataProvider.tripCircuitOn(PL);

    String id = syncId(post(SYNC));

    assertThat(finished(id))
        .containsEntry(
            OUTCOMES,
            List.of(
                Map.of(COMPETITION, PL, STATUS, "FAILED", "failure", FakeDataProvider.TRIPPED),
                Map.of(COMPETITION, BL1, STATUS, "CIRCUIT_OPEN")));
  }

  @Test
  void latestIsTheSyncPostedLast() throws IOException, InterruptedException {
    finished(syncId(post(SYNC)));
    String last = syncId(post(SYNC_PL));
    finished(last);

    assertThat(body(get(LATEST, LATEST))).containsEntry("id", last);
  }

  @Test
  void latestBeforeAnySyncIsTheSyncNotFoundProblem() throws IOException, InterruptedException {
    assertThat(body(get(LATEST, LATEST)))
        .containsEntry(STATUS, 404)
        .containsEntry(CODE, "catalog.sync-not-found");
  }

  @Test
  void unknownIdIsTheSyncNotFoundProblem() throws IOException, InterruptedException {
    assertThat(body(get(ONE, "/sync/01900000-0000-7000-8000-0000000000aa")))
        .containsEntry(STATUS, 404)
        .containsEntry(CODE, "catalog.sync-not-found");
  }

  @Test
  void idThatIsNotCanonicalUuidIsAnInvalidRequestNamingTheId()
      throws IOException, InterruptedException {
    assertThat(body(get(ONE, "/sync/1-2-3-4-5")))
        .containsEntry(STATUS, 400)
        .containsEntry(
            "errors",
            List.of(
                Map.of("parameter", "id", "detail", "The value does not have the expected type.")));
  }

  @ParameterizedTest
  @CsvSource({"POST, /sync", "GET, /sync/latest"})
  void syncIsNotOnThePublicPort(String method, String path)
      throws IOException, InterruptedException {
    HttpResponse<String> response =
        send(
            port,
            path,
            HttpRequest.newBuilder().method(method, HttpRequest.BodyPublishers.noBody()));

    assertThat(body(response)).containsEntry(STATUS, 404).containsEntry(CODE, "common.not-found");
  }

  @Test
  void syncBringsTheSeasonsAndMatchesIntoThePublicApiWithWhenTheSeasonWasUpdated()
      throws IOException, InterruptedException {
    dataProvider.provide(PL, premierLeague(FINISHED_MATCH, SCHEDULED_MATCH));

    finished(syncId(post(SYNC_PL)));

    Map<String, Object> season = onlySeason();
    assertThat(List.of(season.get("label"), season.get("updatedAt"), matchStatuses(season)))
        .containsExactly("2025/26", "2026-01-01T00:00:00Z", List.of("FINISHED", "SCHEDULED"));
  }

  @Test
  void syncingAgainGivesTheSameCatalogAndKeepsTheMatchTheDataProviderNoLongerSends()
      throws IOException, InterruptedException {
    dataProvider.provide(PL, premierLeague(FINISHED_MATCH, SCHEDULED_MATCH));
    finished(syncId(post(SYNC_PL)));
    String once = publicGet("/seasons/" + onlySeason().get("id") + "/matches").body();
    dataProvider.provide(PL, premierLeague(SCHEDULED_MATCH));

    finished(syncId(post(SYNC_PL)));

    assertThat(publicGet("/seasons/" + onlySeason().get("id") + "/matches").body()).isEqualTo(once);
  }

  private Map<String, Object> onlySeason() throws IOException, InterruptedException {
    Object competition = items(publicGet("/competitions")).getFirst().get("id");
    return items(publicGet("/competitions/" + competition + "/seasons")).getFirst();
  }

  private List<Object> matchStatuses(Map<String, Object> season)
      throws IOException, InterruptedException {
    return items(publicGet("/seasons/" + season.get("id") + "/matches")).stream()
        .map(match -> match.get(STATUS))
        .toList();
  }

  private static ProvidedCompetition premierLeague(ProvidedMatch... matches) {
    return new ProvidedCompetition(
        PREMIER_LEAGUE.reference(),
        PREMIER_LEAGUE.name(),
        PREMIER_LEAGUE.area(),
        List.of(
            new ProvidedSeason(
                SEASON_2025, LocalDate.parse("2025-08-15"), LocalDate.parse("2026-05-24"))),
        List.of(matches));
  }

  private static ProvidedMatch match(String id, MatchStatus status, @Nullable MatchResult result) {
    return new ProvidedMatch(
        new ExternalReference(FOOTBALL_DATA, id),
        SEASON_2025,
        new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "57"), "Arsenal FC"),
        new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "61"), "Chelsea FC"),
        Instant.parse("2025-08-15T19:00:00Z").plusSeconds(Long.parseLong(id)),
        status,
        result);
  }

  private static List<Map<String, Object>> items(HttpResponse<String> response) {
    return MAPPER.readValue(response.body(), new TypeReference<PageBody>() {}).items();
  }

  private record PageBody(List<Map<String, Object>> items) {}

  private Map<String, Object> finished(String id) {
    Map<String, Object> finished =
        await()
            .atMost(Duration.ofSeconds(10))
            .until(() -> body(get(ONE, "/sync/" + id)), sync -> sync.containsKey(FINISHED_AT));
    await().atMost(Duration.ofSeconds(10)).until(() -> !lock.held());
    return finished;
  }

  private HttpResponse<String> post(String pathAndQuery) throws IOException, InterruptedException {
    HttpResponse<String> response =
        send(
            managementPort,
            pathAndQuery,
            HttpRequest.newBuilder().POST(HttpRequest.BodyPublishers.noBody()));
    assertThat(CatalogApiContract.violations("POST", SYNC, response))
        .as("POST %s keeps contracts/catalog/openapi.yaml", pathAndQuery)
        .isEmpty();
    return response;
  }

  private HttpResponse<String> get(String template, String path)
      throws IOException, InterruptedException {
    HttpResponse<String> response = send(managementPort, path, HttpRequest.newBuilder());
    assertThat(CatalogApiContract.violations("GET", template, response))
        .as("GET %s keeps contracts/catalog/openapi.yaml", path)
        .isEmpty();
    return response;
  }

  private HttpResponse<String> publicGet(String path) throws IOException, InterruptedException {
    return send(port, path, HttpRequest.newBuilder());
  }

  private static HttpResponse<String> send(int port, String path, HttpRequest.Builder request)
      throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          request.uri(URI.create("http://localhost:" + port + path)).build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }

  private static String syncId(HttpResponse<String> response) {
    return String.valueOf(body(response).get("id"));
  }

  private static Map<String, Object> body(HttpResponse<String> response) {
    return MAPPER.readValue(response.body(), new TypeReference<>() {});
  }
}
