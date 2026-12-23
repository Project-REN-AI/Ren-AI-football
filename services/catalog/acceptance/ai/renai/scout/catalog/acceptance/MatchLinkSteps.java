// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.acceptance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.cucumber.datatable.DataTable;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

class MatchLinkSteps {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Duration LINK_DEADLINE = Duration.ofSeconds(60);
  private static final Duration POLL_INTERVAL = Duration.ofMillis(250);
  private static final String COMMIT = "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb";
  private static final String SHA256 = "0".repeat(64);
  private static final String ITEMS = "items";
  private static final String SEASON = "season";
  private static final String HOME_TEAM = "homeTeam";
  private static final String AWAY_TEAM = "awayTeam";
  private static final String HOME = "home";
  private static final String AWAY = "away";
  private static final String NAME = "name";
  private static final String EXTERNAL_ID = "externalId";
  private static final String LIMIT = "?limit=200";
  private static final Map<String, String> NO_QUERY = Map.of();
  private static final Map<String, String> NO_HEADERS = Map.of();
  private static final Map<String, String> FOOTBALL_DATA_KEY =
      Map.of("X-Auth-Token", ServiceUnderTest.FOOTBALL_DATA_KEY);
  private static final String STARTS_AT = "starts at";

  @LocalServerPort private int port;
  @LocalManagementPort private int managementPort;

  private final Infrastructure infrastructure = Infrastructure.started();
  private final StubServer stubs = new StubServer(infrastructure.wireMockUrl());
  private final Map<String, String> competitionNames = new HashMap<>();
  private final ArrayNode matchesRecords = JSON.createArrayNode();
  private final Map<Long, String> batchEvents = new HashMap<>();
  private final Map<String, ServedCompetition> servedCompetitions = new HashMap<>();

  @Before
  void forgetEveryStub() {
    stubs.reset();
  }

  @Given(
      "football-data.org serves the competition {string} whose season runs from {string} to"
          + " {string} with the match {string} against {string} at {string}")
  void footballDataServesTheCompetition(
      String code, String startDate, String endDate, String home, String away, String startsAt) {
    String name = "FIFA World Cup";
    competitionNames.put(code, name);
    long season = idOf(code + startDate);
    ObjectNode competition = JSON.createObjectNode().put("id", idOf(code)).put(NAME, name);
    competition.putObject("area").put(NAME, "World");
    competition
        .putArray("seasons")
        .addObject()
        .put("id", season)
        .put("startDate", startDate)
        .put("endDate", endDate);
    ServedCompetition served = new ServedCompetition(season, JSON.createArrayNode());
    servedCompetitions.put(code, served);
    stubs.answer("/v4/competitions/" + code, NO_QUERY, FOOTBALL_DATA_KEY, competition.toString());
    serveMatch(code, served, home, away, startsAt);
  }

  @Given("football-data.org also serves these matches of the competition {string}:")
  void footballDataAlsoServesTheseMatches(String code, DataTable table) {
    ServedCompetition served =
        Objects.requireNonNull(servedCompetitions.get(code), "unknown competition " + code);
    for (Map<String, String> row : table.asMaps()) {
      serveMatch(
          code,
          served,
          Objects.requireNonNull(row.get(HOME)),
          Objects.requireNonNull(row.get(AWAY)),
          Objects.requireNonNull(row.get(STARTS_AT)));
    }
  }

  @Given("the catalog synced the competition {string}")
  void theCatalogSyncedTheCompetition(String code) {
    HttpResponse<String> started =
        send(managementPort, "/sync?competition=" + code, HttpRequest.BodyPublishers.noBody());
    assertThat(started.statusCode()).isEqualTo(202);
    String sync = JSON.readTree(started.body()).path("id").asString();
    JsonNode finished =
        await()
            .atMost(LINK_DEADLINE)
            .pollInterval(POLL_INTERVAL)
            .until(() -> getJson(managementPort, "/sync/" + sync), s -> s.has("finishedAt"));
    assertThat(finished.path("outcomes").path(0).path("status").asString()).isEqualTo("SYNCED");
  }

  @Given(
      "the catalog maps the StatsBomb edition {long} {long} to the season {int} of the competition"
          + " {string}")
  void theCatalogMapsTheEdition(long competition, long season, int year, String code) {
    assertThat(ServiceUnderTest.EDITIONS)
        .contains(new ServiceUnderTest.MappedEdition(competition, season, code, year));
  }

  @Given("the catalog aliases the StatsBomb team {string} to the team {string}")
  void theCatalogAliasesTheTeam(String statsBomb, String catalog) {
    assertThat(ServiceUnderTest.TEAM_ALIASES)
        .contains(new ServiceUnderTest.TeamAlias(statsBomb, catalog));
  }

  @Given("the ingestion keeps the matches of the StatsBomb edition {long} {long}:")
  void theIngestionKeepsTheMatchesOfTheEdition(long competition, long season, DataTable table) {
    ArrayNode matches = JSON.createArrayNode();
    for (Map<String, String> row : table.asMaps()) {
      long match = Long.parseLong(Objects.requireNonNull(row.get("match")));
      String home = Objects.requireNonNull(row.get(HOME));
      String away = Objects.requireNonNull(row.get(AWAY));
      matches.add(
          statsBombMatch(
              match,
              competition,
              season,
              home,
              away,
              Objects.requireNonNull(row.get("date")),
              Objects.requireNonNull(row.get("kick off"))));
      batchEvents.put(match, keptBatch(match, competition, season, home, away));
    }
    String matchesRecord = UUID.randomUUID().toString();
    ObjectNode record =
        matchesRecords
            .addObject()
            .put("id", matchesRecord)
            .put("source", "statsbomb")
            .put("kind", "matches")
            .put("competition", competition)
            .put(SEASON, season);
    record.set("latest", version(matches.toString()));
    ObjectNode page = JSON.createObjectNode();
    page.set(ITEMS, matchesRecords);
    page.put("offset", 0).put("limit", 50).put("total", matchesRecords.size());
    stubs.answer("/raw-records", Map.of("kind", "matches"), NO_HEADERS, page.toString());
    stubs.answer(content(matchesRecord), NO_QUERY, NO_HEADERS, matches.toString());
  }

  @Given("the lineups of the StatsBomb match {long} bring these players:")
  void theLineupsBringThesePlayers(long match, DataTable table) {
    JsonNode event =
        JSON.readTree(
            Objects.requireNonNull(batchEvents.get(match), "no batch kept for match " + match));
    Map<String, ArrayNode> squads = new LinkedHashMap<>();
    for (Map<String, String> row : table.asMaps()) {
      ObjectNode player =
          squads
              .computeIfAbsent(
                  Objects.requireNonNull(row.get("team")), team -> JSON.createArrayNode())
              .addObject()
              .put("player_id", Long.parseLong(Objects.requireNonNull(row.get("id"))))
              .put("player_name", row.get(NAME))
              .put("jersey_number", 7);
      player.putNull("player_nickname");
      player.putArray("cards");
      player.putArray("positions");
    }
    ArrayNode lineups = JSON.createArrayNode();
    squads.forEach((team, squad) ->
        lineups.addObject().put("team_id", idOf(team)).put("team_name", team).set("lineup", squad));
    stubs.answer(
        content(event.path("rawRecords").path("lineups").path("id").asString()),
        NO_QUERY,
        NO_HEADERS,
        lineups.toString());
  }

  @When(
      "the ingestion tells, in order, that the batch of each of the StatsBomb matches {string} was"
          + " ingested")
  void theIngestionTellsThatTheBatchesWereIngested(String matches) {
    for (String match : matches.split(",", -1)) {
      long id = Long.parseLong(match.strip());
      infrastructure
          .broker()
          .produce(
              Infrastructure.INGESTION_TOPIC,
              String.valueOf(id),
              Objects.requireNonNull(batchEvents.get(id), "no batch kept for match " + id));
    }
  }

  @Then("the season {int} of the competition {string} lists only these matches:")
  void theSeasonListsOnlyTheseMatches(int year, String code, DataTable table) {
    List<List<String>> expected =
        table.asMaps().stream()
            .map(row -> List.of(row.get(HOME), row.get(AWAY), row.get(STARTS_AT)))
            .toList();
    eventually(() -> {
      List<List<String>> listed = new ArrayList<>();
      for (JsonNode match : itemsOf(getJson(port, matchesPath(year, code)))) {
        listed.add(
            List.of(
                match.path(HOME_TEAM).path(NAME).asString(),
                match.path(AWAY_TEAM).path(NAME).asString(),
                match.path("startsAt").asString()));
      }
      assertThat(listed).isEqualTo(expected);
    });
  }

  @Then("the competition {string} lists the season {int}")
  void theCompetitionListsTheSeason(String code, int year) {
    eventually(() -> assertThat(seasonId(year, code)).isNotEmpty());
  }

  @Then("the season {int} of the competition {string} has only the teams {string}")
  void theSeasonHasOnlyTheTeams(int year, String code, String teams) {
    List<String> expected = List.of(teams.split(",\\s*", -1));
    eventually(() -> {
      String season = seasonId(year, code);
      assertThat(season).isNotEmpty();
      List<String> listed =
          itemsOf(getJson(port, "/seasons/" + season + "/teams" + LIMIT)).stream()
              .map(team -> team.path(NAME).asString())
              .sorted()
              .toList();
      assertThat(listed).isEqualTo(expected);
    });
  }

  @Then(
      "the season {int} of the competition {string} lists only these matches between the teams"
          + " {string}:")
  void theSeasonListsOnlyTheseMatchesBetween(int year, String code, String teams, DataTable table) {
    List<String> among = List.of(teams.split(",\\s*", -1));
    List<List<String>> expected =
        table.asMaps().stream()
            .map(row -> List.of(row.get(HOME), row.get(AWAY), row.get(STARTS_AT)))
            .toList();
    eventually(() -> {
      List<List<String>> listed = new ArrayList<>();
      for (JsonNode match : itemsOf(getJson(port, matchesPath(year, code)))) {
        String home = match.path(HOME_TEAM).path(NAME).asString();
        String away = match.path(AWAY_TEAM).path(NAME).asString();
        if (among.contains(home) && among.contains(away)) {
          listed.add(List.of(home, away, match.path("startsAt").asString()));
        }
      }
      assertThat(listed).isEqualTo(expected);
    });
  }

  @Then("the season {int} of the competition {string} has no team {string}")
  void theSeasonHasNoTeam(int year, String code, String team) {
    eventually(() -> {
      String season = seasonId(year, code);
      assertThat(season).isNotEmpty();
      assertThat(itemsOf(getJson(port, "/seasons/" + season + "/teams" + LIMIT)))
          .extracting(listed -> listed.path(NAME).asString())
          .doesNotContain(team);
    });
  }

  @Then(
      "the page of the match {string} against {string} of the season {int} of the competition"
          + " {string} shows it {string}")
  void thePageOfTheMatchShowsIt(String home, String away, int year, String code, String status) {
    eventually(() -> {
      String match = matchBetween(home, away, year, code).path("id").asString();
      HttpResponse<String> page = get(port, "/matches/" + match);
      assertThat(page.statusCode()).isEqualTo(200);
      JsonNode body = JSON.readTree(page.body());
      assertThat(
              List.of(
                  body.path(HOME_TEAM).path(NAME).asString(),
                  body.path(AWAY_TEAM).path(NAME).asString(),
                  body.path("status").asString()))
          .containsExactly(home, away, status);
    });
  }

  @Then(
      "the management gives, for the match {string} against {string} of the season {int} of the"
          + " competition {string}, the StatsBomb match {long}, the StatsBomb ids of both teams and"
          + " these players:")
  void theManagementGivesTheStatsBombIds(
      String home, String away, int year, String code, long statsBombMatch, DataTable table) {
    List<List<String>> expected =
        table.asMaps().stream().map(row -> List.of(row.get("id"), row.get(NAME))).toList();
    eventually(() -> {
      JsonNode match = matchBetween(home, away, year, code);
      JsonNode references = getJson(managementPort, referencesPath(match));
      List<List<String>> players = new ArrayList<>();
      for (JsonNode player : references.path("players")) {
        players.add(
            List.of(
                player.path(EXTERNAL_ID).asString(),
                getJson(port, "/players/" + player.path("id").asString()).path(NAME).asString()));
      }
      assertThat(players).containsExactlyInAnyOrderElementsOf(expected);
      assertThat(
              List.of(
                  idsOf(references.path("match")),
                  idsOf(references.path(HOME_TEAM)),
                  idsOf(references.path(AWAY_TEAM))))
          .containsExactly(
              List.of(match.path("id").asString(), String.valueOf(statsBombMatch)),
              List.of(match.path(HOME_TEAM).path("id").asString(), String.valueOf(idOf(home))),
              List.of(match.path(AWAY_TEAM).path("id").asString(), String.valueOf(idOf(away))));
    });
  }

  @Then(
      "the management answers the problem {string} for the StatsBomb ids of the match {string}"
          + " against {string} of the season {int} of the competition {string}")
  void theManagementAnswersTheProblem(
      String problem, String home, String away, int year, String code) {
    eventually(() -> {
      HttpResponse<String> response =
          get(managementPort, referencesPath(matchBetween(home, away, year, code)));
      assertThat(
              List.of(
                  response.statusCode(), JSON.readTree(response.body()).path("code").asString()))
          .containsExactly(404, problem);
    });
  }

  private JsonNode matchBetween(String home, String away, int year, String code) {
    return itemsOf(getJson(port, matchesPath(year, code))).stream()
        .filter(m -> m.path(HOME_TEAM).path(NAME).asString().equals(home))
        .filter(m -> m.path(AWAY_TEAM).path(NAME).asString().equals(away))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no match " + home + " against " + away));
  }

  private static String referencesPath(JsonNode match) {
    return "/matches/" + match.path("id").asString() + "/references/statsbomb";
  }

  private static List<String> idsOf(JsonNode entity) {
    return List.of(entity.path("id").asString(), entity.path(EXTERNAL_ID).asString());
  }

  private void serveMatch(
      String code, ServedCompetition served, String home, String away, String startsAt) {
    ObjectNode match =
        served
            .matches()
            .addObject()
            .put("id", idOf(home + away + startsAt))
            .put("utcDate", startsAt)
            .put("status", "FINISHED");
    match.putObject(SEASON).put("id", served.season());
    match.putObject(HOME_TEAM).put("id", idOf(home)).put(NAME, home);
    match.putObject(AWAY_TEAM).put("id", idOf(away)).put(NAME, away);
    ObjectNode score = match.putObject("score").put("duration", "PENALTY_SHOOTOUT");
    score.putObject("regularTime").put(HOME, 2).put(AWAY, 2);
    score.putObject("extraTime").put(HOME, 1).put(AWAY, 1);
    score.putObject("penalties").put(HOME, 4).put(AWAY, 2);
    ObjectNode matches = JSON.createObjectNode();
    matches.set("matches", served.matches());
    stubs.answer(
        "/v4/competitions/" + code + "/matches", NO_QUERY, FOOTBALL_DATA_KEY, matches.toString());
  }

  private String keptBatch(long match, long competition, long season, String home, String away) {
    String events = UUID.randomUUID().toString();
    stubs.answer(content(events), NO_QUERY, NO_HEADERS, "[]");
    ArrayNode teams = JSON.createArrayNode();
    teams.addObject().put("team_id", idOf(home)).put("team_name", home).putArray("lineup");
    teams.addObject().put("team_id", idOf(away)).put("team_name", away).putArray("lineup");
    String lineups = UUID.randomUUID().toString();
    stubs.answer(content(lineups), NO_QUERY, NO_HEADERS, teams.toString());
    ObjectNode event =
        JSON.createObjectNode()
            .put("batch", UUID.randomUUID().toString())
            .put("match", match)
            .put("competition", competition)
            .put(SEASON, season)
            .put("commit", COMMIT);
    ObjectNode rawRecords = event.putObject("rawRecords");
    rawRecords.putObject("events").put("id", events).put("version", 1);
    rawRecords.putObject("lineups").put("id", lineups).put("version", 1);
    return event.toString();
  }

  private static ObjectNode statsBombMatch(
      long match,
      long competition,
      long season,
      String home,
      String away,
      String date,
      String kickOff) {
    ObjectNode node =
        JSON.createObjectNode()
            .put("match_id", match)
            .put("match_date", date)
            .put("kick_off", kickOff);
    node.putObject("competition")
        .put("competition_id", competition)
        .put("competition_name", "FIFA World Cup")
        .put("country_name", "International");
    node.putObject(SEASON).put("season_id", season).put("season_name", date.substring(0, 4));
    node.set("home_team", statsBombTeam(HOME, home));
    node.set("away_team", statsBombTeam(AWAY, away));
    node.put("home_score", 1)
        .put("away_score", 0)
        .put("match_status", "available")
        .put("last_updated", "2023-02-07T23:43:31.580")
        .put("match_week", 1);
    node.putObject("metadata").put("data_version", "1.1.0");
    node.putObject("competition_stage").put("id", 26).put(NAME, "Final");
    return node;
  }

  private static ObjectNode statsBombTeam(String side, String name) {
    ObjectNode team =
        JSON.createObjectNode()
            .put(side + "_team_id", idOf(name))
            .put(side + "_team_name", name)
            .put(side + "_team_gender", "male");
    team.putObject("country").put("id", idOf("country " + name)).put(NAME, name);
    return team;
  }

  private static ObjectNode version(String content) {
    ObjectNode version =
        JSON.createObjectNode()
            .put("version", 1)
            .put("commit", COMMIT)
            .put("sha256", SHA256)
            .put("size", content.getBytes(StandardCharsets.UTF_8).length);
    version.putObject("validation").put("passed", true);
    return version;
  }

  private static String content(String rawRecord) {
    return "/raw-records/" + rawRecord + "/versions/1/content";
  }

  private static long idOf(String name) {
    return Math.floorMod(name.hashCode(), 1_000_000L);
  }

  private String matchesPath(int year, String code) {
    String season = seasonId(year, code);
    assertThat(season).as("season %s of %s", year, code).isNotEmpty();
    return "/seasons/" + season + "/matches" + LIMIT;
  }

  private String seasonId(int year, String code) {
    String name = Objects.requireNonNull(competitionNames.get(code), "unknown competition " + code);
    String competition =
        itemsOf(getJson(port, "/competitions" + LIMIT)).stream()
            .filter(c -> c.path(NAME).asString().equals(name))
            .map(c -> c.path("id").asString())
            .findFirst()
            .orElseThrow(() -> new AssertionError("the catalog has no competition " + name));
    return itemsOf(getJson(port, "/competitions/" + competition + "/seasons" + LIMIT)).stream()
        .filter(s -> s.path("label").asString().equals(String.valueOf(year)))
        .map(s -> s.path("id").asString())
        .findFirst()
        .orElse("");
  }

  private static void eventually(Runnable assertion) {
    await()
        .atMost(LINK_DEADLINE)
        .pollInterval(POLL_INTERVAL)
        .ignoreExceptions()
        .untilAsserted(assertion::run);
  }

  private static List<JsonNode> itemsOf(JsonNode page) {
    return StreamSupport.stream(page.path(ITEMS).spliterator(), false).toList();
  }

  private static JsonNode getJson(int port, String path) {
    HttpResponse<String> response = get(port, path);
    assertThat(response.statusCode()).as("GET %s", path).isEqualTo(200);
    return JSON.readTree(response.body());
  }

  private static HttpResponse<String> get(int port, String path) {
    return request(port, path, "GET", HttpRequest.BodyPublishers.noBody());
  }

  private static HttpResponse<String> send(int port, String path, HttpRequest.BodyPublisher body) {
    return request(port, path, "POST", body);
  }

  private static HttpResponse<String> request(
      int port, String path, String method, HttpRequest.BodyPublisher body) {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
              .method(method, body)
              .build(),
          HttpResponse.BodyHandlers.ofString());
    } catch (IOException e) {
      throw new IllegalStateException("could not reach the catalog at " + path, e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted while reaching the catalog at " + path, e);
    }
  }

  private record ServedCompetition(long season, ArrayNode matches) {}
}
