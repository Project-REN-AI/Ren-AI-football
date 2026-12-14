// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.Match;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.Player;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.domain.ProvidedMatch;
import ai.renai.scout.catalog.domain.ProvidedSeason;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.domain.Season;
import ai.renai.scout.catalog.domain.SquadMembership;
import ai.renai.scout.catalog.domain.Team;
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
import java.util.Arrays;
import java.util.List;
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
class DataProviderPurgeHttpTest {

  private static final String PL = "PL";
  private static final String FOOTBALL_DATA = "football-data";
  private static final String STATSBOMB = "statsbomb";
  private static final String PURGE_TEMPLATE = "/data-providers/{provider}/purge";
  private static final String COMPETITIONS = "/competitions";
  private static final String PURGE_FOOTBALL_DATA = "/data-providers/football-data/purge";
  private static final String STATUS = "status";
  private static final String CODE = "code";
  private static final String TOTAL = "total";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final ExternalReference SEASON_2025 = new ExternalReference(FOOTBALL_DATA, "2403");
  private static final ExternalReference ARSENAL = new ExternalReference(FOOTBALL_DATA, "57");
  private static final ExternalReference CHELSEA = new ExternalReference(FOOTBALL_DATA, "61");
  private static final ExternalReference OPENING_MATCH =
      new ExternalReference(FOOTBALL_DATA, "537785");
  private static final ExternalReference RETURN_MATCH =
      new ExternalReference(FOOTBALL_DATA, "537788");
  private static final ProvidedCompetition PREMIER_LEAGUE =
      new ProvidedCompetition(
          new ExternalReference(FOOTBALL_DATA, "2021"),
          "Premier League",
          "England",
          List.of(
              new ProvidedSeason(
                  SEASON_2025, LocalDate.parse("2025-08-15"), LocalDate.parse("2026-05-24"))),
          List.of(
              match(OPENING_MATCH, ARSENAL, CHELSEA, "2025-08-17T15:30:00Z"),
              match(RETURN_MATCH, CHELSEA, ARSENAL, "2026-01-17T15:30:00Z")));

  @Autowired private FakeCatalogCache cache;
  @Autowired private FakeCatalogLock lock;
  @Autowired private FakeCatalogStore store;
  @Autowired private FakeCatalogSyncStore syncs;
  @Autowired private FakeDataProvider dataProvider;
  @LocalServerPort private int port;
  @LocalManagementPort private int managementPort;

  @BeforeEach
  void syncThePremierLeagueFromFootballData() throws IOException, InterruptedException {
    cache.clear();
    lock.clear();
    store.clear();
    syncs.clear();
    dataProvider.clear();
    dataProvider.provide(PL, PREMIER_LEAGUE);
    HttpResponse<String> started =
        send(
            managementPort,
            "/sync",
            HttpRequest.newBuilder().POST(HttpRequest.BodyPublishers.noBody()));
    String id = String.valueOf(body(started).get("id"));
    await()
        .atMost(Duration.ofSeconds(10))
        .until(
            () -> body(send(managementPort, "/sync/" + id, HttpRequest.newBuilder())),
            sync -> sync.containsKey("finishedAt"));
    await().atMost(Duration.ofSeconds(10)).until(() -> !lock.held());
  }

  @Test
  void purgeDeletesWhatOnlyTheDataProviderKnowsAndAnswersTheCounts()
      throws IOException, InterruptedException {
    HttpResponse<String> response = purge(PURGE_FOOTBALL_DATA);

    assertThat(List.of(response.statusCode(), body(response)))
        .containsExactly(
            200,
            Map.of(
                "dataProvider",
                FOOTBALL_DATA,
                "deleted",
                counts(1, 1, 2, 0, 2),
                "unlinked",
                counts(0, 0, 0, 0, 0)));
  }

  @Test
  void readAfterThePurgeNoLongerShowsThePurgedData() throws IOException, InterruptedException {
    String matches = matchesOf(onlySeasonId());
    cacheRead(COMPETITIONS);
    cacheRead(matches);

    purge(PURGE_FOOTBALL_DATA);

    assertThat(Arrays.asList(field(COMPETITIONS, TOTAL), field(matches, CODE)))
        .containsExactly(0, "catalog.season-not-found");
  }

  @Test
  void purgeKeepsTheMatchAnotherDataProviderAlsoKnowsWithWhatItNeeds()
      throws IOException, InterruptedException {
    Match shared = savedMatch(OPENING_MATCH);
    store.saveMatch(shared, new ExternalReference(STATSBOMB, "3869685"));
    String matches = matchesOf(onlySeasonId());
    cacheRead(matches);

    Map<String, Object> purged = body(purge(PURGE_FOOTBALL_DATA));

    assertThat(
            List.of(
                purged.get("deleted"),
                purged.get("unlinked"),
                matchIds(matches),
                store.matchReferencedBy(OPENING_MATCH).isPresent()))
        .containsExactly(
            counts(0, 0, 0, 0, 1), counts(1, 1, 2, 0, 1), List.of(shared.id().toString()), false);
  }

  @Test
  void purgeTakesThePlayerOutOfTheSquadOfTheTeamItKeeps() throws IOException, InterruptedException {
    Team arsenal = store.teamReferencedBy(ARSENAL).orElseThrow();
    Season season = store.seasonReferencedBy(SEASON_2025).orElseThrow();
    store.saveTeam(arsenal, new ExternalReference(STATSBOMB, "1"));
    store.saveSeason(season, new ExternalReference(STATSBOMB, "317"));
    Player saka =
        new Player(UUID.fromString("01900000-0000-7000-8000-0000000000a1"), "Saka", null, null);
    store.savePlayer(saka, new ExternalReference(FOOTBALL_DATA, "7784"));
    store.saveSquadMembership(new SquadMembership(saka, arsenal.id(), season.id(), 7, null));
    String squad = "/teams/" + arsenal.id() + "/squad?season=" + season.id();
    String player = "/players/" + saka.id();
    cacheRead(squad);
    cacheRead(player);

    purge(PURGE_FOOTBALL_DATA);

    assertThat(Arrays.asList(field(squad, TOTAL), field(player, CODE)))
        .containsExactly(0, "catalog.player-not-found");
  }

  @Test
  void purgeTakesThePurgedTeamOutOfTheSquadsOfThePlayerItKeeps()
      throws IOException, InterruptedException {
    Team arsenal = store.teamReferencedBy(ARSENAL).orElseThrow();
    Season season = store.seasonReferencedBy(SEASON_2025).orElseThrow();
    store.saveSeason(season, new ExternalReference(STATSBOMB, "317"));
    Player saka = savedPlayer();
    store.saveSquadMembership(new SquadMembership(saka, arsenal.id(), season.id(), 7, null));
    String squads = squadsOf(saka);
    cacheRead(squads);

    purge(PURGE_FOOTBALL_DATA);

    assertThat(field(squads, TOTAL)).isEqualTo(0);
  }

  @Test
  void purgeTakesThePurgedSeasonOutOfTheSquadsOfThePlayerItKeeps()
      throws IOException, InterruptedException {
    Season season = store.seasonReferencedBy(SEASON_2025).orElseThrow();
    Team arsenalWomen =
        Team.named(
            UUID.fromString("01900000-0000-7000-8000-0000000000a2"),
            "Arsenal Women FC",
            Instant.parse("2025-07-01T00:00:00Z"));
    store.saveTeam(arsenalWomen, new ExternalReference(STATSBOMB, "968"));
    store.addTeamToSeason(season.id(), arsenalWomen.id());
    Player saka = savedPlayer();
    store.saveSquadMembership(new SquadMembership(saka, arsenalWomen.id(), season.id(), 7, null));
    String squads = squadsOf(saka);
    cacheRead(squads);

    purge(PURGE_FOOTBALL_DATA);

    assertThat(Arrays.asList(field(squads, TOTAL), store.team(arsenalWomen.id()).isPresent()))
        .containsExactly(0, true);
  }

  @Test
  void unknownDataProviderIsTheUnknownDataProviderProblemAndPurgesNothing()
      throws IOException, InterruptedException {
    Map<String, Object> problem = body(purge("/data-providers/opta/purge"));

    assertThat(Arrays.asList(problem.get(STATUS), problem.get(CODE), field(COMPETITIONS, TOTAL)))
        .containsExactly(422, "catalog.unknown-data-provider", 1);
  }

  @Test
  void purgeWhileSyncHoldsTheLockIsTheSyncInProgressProblemAndPurgesNothing()
      throws IOException, InterruptedException {
    lock.acquire(UUID.fromString("01900000-0000-7000-8000-0000000000ff"));

    Map<String, Object> problem = body(purge(PURGE_FOOTBALL_DATA));

    assertThat(Arrays.asList(problem.get(STATUS), problem.get(CODE), field(COMPETITIONS, TOTAL)))
        .containsExactly(409, "catalog.sync-in-progress", 1);
  }

  @Test
  void purgeReleasesTheLockOnceItEnds() throws IOException, InterruptedException {
    purge(PURGE_FOOTBALL_DATA);

    assertThat(lock.held()).isFalse();
  }

  @Test
  void purgeIsNotOnThePublicPort() throws IOException, InterruptedException {
    Map<String, Object> problem =
        body(
            send(
                port,
                PURGE_FOOTBALL_DATA,
                HttpRequest.newBuilder().POST(HttpRequest.BodyPublishers.noBody())));

    assertThat(Arrays.asList(problem.get(STATUS), problem.get(CODE), field(COMPETITIONS, TOTAL)))
        .containsExactly(404, "common.not-found", 1);
  }

  private static Map<String, Object> counts(
      int competitions, int seasons, int teams, int players, int matches) {
    return Map.of(
        "competitions",
        competitions,
        "seasons",
        seasons,
        "teams",
        teams,
        "players",
        players,
        "matches",
        matches);
  }

  private Player savedPlayer() {
    Player saka =
        new Player(UUID.fromString("01900000-0000-7000-8000-0000000000a1"), "Saka", null, null);
    store.savePlayer(saka, new ExternalReference(STATSBOMB, "7784"));
    return saka;
  }

  private static String squadsOf(Player player) {
    return "/players/" + player.id() + "/squads";
  }

  private Match savedMatch(ExternalReference reference) {
    return store.matchReferencedBy(reference).orElseThrow();
  }

  private String onlySeasonId() {
    return store.seasonReferencedBy(SEASON_2025).orElseThrow().id().toString();
  }

  private static String matchesOf(String season) {
    return "/seasons/" + season + "/matches";
  }

  private @Nullable Object field(String path, String name)
      throws IOException, InterruptedException {
    return body(publicGet(path)).get(name);
  }

  private List<String> matchIds(String matches) throws IOException, InterruptedException {
    return MAPPER.readValue(publicGet(matches).body(), PageBody.class).items().stream()
        .map(match -> String.valueOf(match.get("id")))
        .toList();
  }

  private record PageBody(List<Map<String, Object>> items) {}

  private static ProvidedMatch match(
      ExternalReference reference, ExternalReference home, ExternalReference away, String at) {
    return new ProvidedMatch(
        reference,
        SEASON_2025,
        new ProvidedTeam(home, home.equals(ARSENAL) ? "Arsenal FC" : "Chelsea FC"),
        new ProvidedTeam(away, away.equals(ARSENAL) ? "Arsenal FC" : "Chelsea FC"),
        Instant.parse(at),
        MatchStatus.SCHEDULED,
        null);
  }

  private HttpResponse<String> purge(String path) throws IOException, InterruptedException {
    HttpResponse<String> response =
        send(
            managementPort,
            path,
            HttpRequest.newBuilder().POST(HttpRequest.BodyPublishers.noBody()));
    assertThat(CatalogApiContract.violations("POST", PURGE_TEMPLATE, response))
        .as("POST %s keeps contracts/catalog/openapi.yaml", path)
        .isEmpty();
    return response;
  }

  private void cacheRead(String path) throws IOException, InterruptedException {
    assertThat(publicGet(path).statusCode()).as("GET %s before the purge", path).isEqualTo(200);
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

  private static Map<String, Object> body(HttpResponse<String> response) {
    return MAPPER.readValue(response.body(), new TypeReference<>() {});
  }
}
