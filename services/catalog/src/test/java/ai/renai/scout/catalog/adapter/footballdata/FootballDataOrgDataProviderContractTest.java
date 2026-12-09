// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ai.renai.scout.catalog.domain.DataProvider;
import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.domain.MatchResult;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.domain.ProvidedMatch;
import ai.renai.scout.catalog.domain.ProvidedSeason;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.support.DataProviderContract;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeTokenBucket;
import ai.renai.scout.catalog.support.FootballDataOrgWireMock;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

@Tag("integration")
@Testcontainers
@Execution(ExecutionMode.SAME_THREAD)
class FootballDataOrgDataProviderContractTest extends DataProviderContract {

  private static final String API_KEY = "test-key";
  private static final String PL = "PL";
  private static final String INVALID_RESPONSE = "invalid-response";
  private static final Duration TIMEOUT = Duration.ofSeconds(1);
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final String REGULAR_SCORE =
      """
      {"winner": "HOME_TEAM", "duration": "REGULAR",
       "fullTime": {"home": 1, "away": 0}, "halfTime": {"home": 0, "away": 0}}
      """;
  private static final int QUOTA = 10;
  private static final String RETRY_AFTER = "Retry-After";
  private static final String RATE_LIMITED = "{\"message\": \"You reached your request limit.\"}";
  private static final FootballDataOrgWireMock FOOTBALL_DATA = new FootballDataOrgWireMock();

  @Container static final GenericContainer<?> CONTAINER = FOOTBALL_DATA.container();

  @BeforeEach
  void startEmpty() {
    FOOTBALL_DATA.reset();
    FOOTBALL_DATA.rejectKeysOtherThan(API_KEY);
  }

  @Override
  protected void givenCompetition(String code, ProvidedCompetition competition) {
    answer(code, 200, competitionJson(code, competition));
    ArrayNode matches = MAPPER.createArrayNode();
    competition.matches().forEach(match -> matches.add(matchJson(match)));
    FOOTBALL_DATA.answerMatches(code, API_KEY, 200, matchesJson(matches));
  }

  @Override
  protected DataProvider newDataProvider() {
    return dataProvider(API_KEY);
  }

  @Test
  void failsWithInvalidCredentialsWhenTheKeyIsNotTheOneTheDataProviderKnows() {
    givenCompetition(PL, PREMIER_LEAGUE);

    assertThat(failure(dataProvider("another-key"))).isEqualTo("invalid-credentials");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"area\": {\"name\": \"England\"}, \"name\": \"Premier League\", \"seasons\": []}",
        "{\"area\": {\"name\": \"England\"}, \"id\": \"2021\", \"name\": \"Premier League\","
            + " \"seasons\": []}",
        "{\"area\": {\"name\": \"England\"}, \"id\": 2021, \"seasons\": []}",
        "{\"area\": {\"name\": \"England\"}, \"id\": 2021, \"name\": \" \", \"seasons\": []}",
        "{\"area\": {\"name\": \"England\"}, \"id\": 2021, \"name\": null, \"seasons\": []}",
        "{\"id\": 2021, \"name\": \"Premier League\", \"seasons\": []}",
        "{\"area\": {}, \"id\": 2021, \"name\": \"Premier League\", \"seasons\": []}",
        "{\"area\": {\"name\": 7}, \"id\": 2021, \"name\": \"Premier League\", \"seasons\": []}",
        "{\"area\": {\"name\": \"England\"}, \"id\": 2021, \"name\": \"Premier League\"}",
        "{\"area\": {\"name\": \"England\"}, \"id\": 2021, \"name\": \"Premier League\","
            + " \"seasons\": [{\"id\": 2403, \"startDate\": \"15/08/2025\","
            + " \"endDate\": \"2026-05-24\"}]}",
        "{\"area\": {\"name\": \"England\"}, \"id\": 2021, \"name\": \"Premier League\","
            + " \"seasons\": [{\"id\": 2403, \"startDate\": \"2025-08-15\"}]}",
        "[]",
        "not json"
      })
  void failsWithInvalidResponseInsteadOfInventingWhatTheCompetitionLacks(String body) {
    answer(PL, 200, body);
    FOOTBALL_DATA.answerMatches(PL, API_KEY, 200, "{\"matches\": []}");

    assertThat(failure(newDataProvider())).isEqualTo(INVALID_RESPONSE);
  }

  @ParameterizedTest
  @CsvSource({
    "SCHEDULED, SCHEDULED",
    "TIMED, SCHEDULED",
    "IN_PLAY, IN_PLAY",
    "PAUSED, IN_PLAY",
    "LIVE, IN_PLAY",
    "EXTRA_TIME, IN_PLAY",
    "PENALTY_SHOOTOUT, IN_PLAY",
    "FINISHED, FINISHED",
    "AWARDED, FINISHED",
    "POSTPONED, POSTPONED",
    "SUSPENDED, POSTPONED",
    "CANCELLED, CANCELLED"
  })
  void translatesTheStatusOfTheDataProviderIntoTheMatchStatus(
      String dataProviderStatus, MatchStatus status) {
    givenMatches(match(dataProviderStatus, REGULAR_SCORE));

    assertThat(onlyMatch().status()).isEqualTo(status);
  }

  @ParameterizedTest
  @ValueSource(strings = {"SCHEDULED", "IN_PLAY", "PAUSED", "POSTPONED", "CANCELLED"})
  void keepsNoResultForMatchThatIsNotFinishedWhateverTheScoreSays(String dataProviderStatus) {
    givenMatches(match(dataProviderStatus, REGULAR_SCORE));

    assertThat(onlyMatch().result()).isNull();
  }

  @Test
  void keepsTheResultOfMatchThatWentToPenaltiesWithoutExtraTime() {
    givenMatches(
        match(
            "FINISHED",
            """
            {"duration": "PENALTY_SHOOTOUT", "fullTime": {"home": 5, "away": 6},
             "regularTime": {"home": 1, "away": 1}, "penalties": {"home": 4, "away": 5}}
            """));

    assertThat(onlyMatch().result())
        .isEqualTo(new MatchResult(new MatchResult.Goals(1, 1), null, new MatchResult.Goals(4, 5)));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"duration\": \"REGULAR\", \"fullTime\": {\"home\": null, \"away\": null}}",
        "{\"duration\": \"REGULAR\", \"fullTime\": {\"home\": -1, \"away\": 0}}",
        "{\"duration\": \"REGULAR\", \"fullTime\": {\"home\": 1.5, \"away\": 0}}",
        "{\"fullTime\": {\"home\": 1, \"away\": 0}}",
        "{\"duration\": \"GOLDEN_GOAL\", \"fullTime\": {\"home\": 1, \"away\": 0}}",
        "{\"duration\": \"EXTRA_TIME\", \"fullTime\": {\"home\": 2, \"away\": 1},"
            + " \"regularTime\": {\"home\": 1, \"away\": 1}}",
        "{\"duration\": \"PENALTY_SHOOTOUT\", \"regularTime\": {\"home\": 1, \"away\": 1},"
            + " \"extraTime\": {\"home\": 0, \"away\": null}, \"penalties\": {\"home\": 4,"
            + " \"away\": 5}}",
        "null"
      })
  void failsWithInvalidResponseForFinishedMatchWithoutResultTheCatalogCanKeep(String score) {
    givenMatches(match("FINISHED", score));

    assertThat(failure(newDataProvider())).isEqualTo(INVALID_RESPONSE);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"status\": \"ABANDONED\", \"utcDate\": \"2025-08-15T19:00:00Z\"}",
        "{\"status\": \"TIMED\"}",
        "{\"status\": \"TIMED\", \"utcDate\": \"2025-08-15 19:00\"}",
        "{\"status\": \"TIMED\", \"utcDate\": \"2025-08-15T19:00:00Z\","
            + " \"homeTeam\": {\"id\": null, \"name\": null}}",
        "{\"status\": \"TIMED\", \"utcDate\": \"2025-08-15T19:00:00Z\","
            + " \"awayTeam\": {\"id\": 61, \"name\": \" \"}}",
        "{\"status\": \"TIMED\", \"utcDate\": \"2025-08-15T19:00:00Z\", \"season\": null}",
        "{\"status\": \"TIMED\", \"utcDate\": \"2025-08-15T19:00:00Z\", \"id\": null}"
      })
  void failsWithInvalidResponseInsteadOfInventingWhatTheMatchLacks(String overrides) {
    ObjectNode match = (ObjectNode) MAPPER.readTree(match("TIMED", REGULAR_SCORE));
    match.remove("utcDate");
    match.setAll((ObjectNode) MAPPER.readTree(overrides));
    givenMatches(MAPPER.writeValueAsString(match));

    assertThat(failure(newDataProvider())).isEqualTo(INVALID_RESPONSE);
  }

  @ParameterizedTest
  @ValueSource(strings = {"{}", "{\"matches\": null}", "[]"})
  void failsWithInvalidResponseWhenTheMatchesAreMissing(String body) {
    answer(PL, 200, competitionJson(PL, PREMIER_LEAGUE));
    FOOTBALL_DATA.answerMatches(PL, API_KEY, 200, body);

    assertThat(failure(newDataProvider())).isEqualTo(INVALID_RESPONSE);
  }

  @ParameterizedTest
  @CsvSource({"404, unknown-competition", "429, rate-limited", "503, server-error"})
  void failsWithTheFailureOfTheStatusTheDataProviderAnswersForTheMatches(
      int status, String failure) {
    answer(PL, 200, competitionJson(PL, PREMIER_LEAGUE));
    FOOTBALL_DATA.answerMatches(PL, API_KEY, status, "{\"message\": \"written by the test\"}");

    assertThat(failure(newDataProvider())).isEqualTo(failure);
  }

  @ParameterizedTest
  @CsvSource({
    "404, unknown-competition",
    "403, access-denied",
    "401, access-denied",
    "429, rate-limited",
    "500, server-error",
    "503, server-error",
    "400, invalid-credentials",
    "409, unexpected-status"
  })
  void failsWithTheFailureOfTheStatusTheDataProviderAnswers(int status, String failure) {
    answer(PL, status, "{\"message\": \"written by the test\"}");

    assertThat(failure(newDataProvider())).isEqualTo(failure);
  }

  @Test
  void failsWithTimeoutWhenTheAnswerTakesLongerThanTheReadTimeout() {
    FOOTBALL_DATA.answerCompetition(PL, API_KEY, 200, "{}", TIMEOUT.multipliedBy(3));

    assertThat(failure(newDataProvider())).isEqualTo("timeout");
  }

  @Test
  void failsWithUnreachableWhenTheConnectionBreaks() {
    FOOTBALL_DATA.resetConnection(PL, API_KEY);

    assertThat(failure(newDataProvider())).isEqualTo("unreachable");
  }

  private static void givenMatches(String... matches) {
    answer(PL, 200, competitionJson(PL, PREMIER_LEAGUE));
    ArrayNode array = MAPPER.createArrayNode();
    Arrays.stream(matches).map(MAPPER::readTree).forEach(array::add);
    FOOTBALL_DATA.answerMatches(PL, API_KEY, 200, matchesJson(array));
  }

  private ProvidedMatch onlyMatch() {
    List<ProvidedMatch> matches = newDataProvider().competition(PL).matches();
    assertThat(matches).hasSize(1);
    return matches.getFirst();
  }

  private static String match(String status, String score) {
    return """
    {
      "area": {"id": 2072, "name": "England", "code": "ENG"},
      "competition": {"id": 2021, "name": "Premier League", "code": "PL"},
      "season": {"id": 2403, "startDate": "2025-08-15", "endDate": "2026-05-24"},
      "id": 537785,
      "utcDate": "2025-08-15T19:00:00Z",
      "status": "%s",
      "matchday": 1,
      "stage": "REGULAR_SEASON",
      "lastUpdated": "2025-08-16T00:20:41Z",
      "homeTeam": {"id": 57, "name": "Arsenal FC", "shortName": "Arsenal", "tla": "ARS"},
      "awayTeam": {"id": 61, "name": "Chelsea FC", "shortName": "Chelsea", "tla": "CHE"},
      "score": %s
    }
    """
        .formatted(status, score);
  }

  private static String competitionJson(String code, ProvidedCompetition competition) {
    ObjectNode body = MAPPER.createObjectNode();
    body.putObject("area").put("id", 2072).put("name", competition.area()).put("code", "ENG");
    body.put("id", Long.parseLong(competition.reference().id()));
    body.put("name", competition.name());
    body.put("code", code);
    body.put("type", "LEAGUE");
    body.put("plan", "TIER_ONE");
    ArrayNode seasons = body.putArray("seasons");
    for (ProvidedSeason season : competition.seasons()) {
      seasons
          .addObject()
          .put("id", Long.parseLong(season.reference().id()))
          .put("startDate", season.startDate().toString())
          .put("endDate", season.endDate().toString())
          .putNull("winner");
    }
    return MAPPER.writeValueAsString(body);
  }

  private static String matchesJson(ArrayNode matches) {
    ObjectNode body = MAPPER.createObjectNode();
    body.putObject("resultSet").put("count", matches.size());
    body.set("matches", matches);
    return MAPPER.writeValueAsString(body);
  }

  private static ObjectNode matchJson(ProvidedMatch match) {
    ObjectNode body = MAPPER.createObjectNode();
    body.putObject("season").put("id", Long.parseLong(match.season().id()));
    body.put("id", Long.parseLong(match.reference().id()));
    body.put("utcDate", match.startsAt().toString());
    body.put("status", dataProviderStatus(match.status()));
    body.set("homeTeam", teamJson(match.homeTeam()));
    body.set("awayTeam", teamJson(match.awayTeam()));
    body.set("score", scoreJson(match.result()));
    return body;
  }

  private static ObjectNode teamJson(ProvidedTeam team) {
    ObjectNode body = MAPPER.createObjectNode();
    body.put("id", Long.parseLong(team.reference().id()));
    body.put("name", team.name());
    body.putNull("crest");
    return body;
  }

  private static String dataProviderStatus(MatchStatus status) {
    return status == MatchStatus.SCHEDULED ? "TIMED" : status.name();
  }

  private static ObjectNode scoreJson(@Nullable MatchResult result) {
    ObjectNode score = MAPPER.createObjectNode();
    if (result == null) {
      score.put("duration", "REGULAR");
      score.putObject("fullTime").putNull("home").putNull("away");
      return score;
    }
    MatchResult.Goals extraTime = result.extraTime();
    MatchResult.Goals penalties = result.penalties();
    int home = result.regularTime().home();
    int away = result.regularTime().away();
    if (penalties != null) {
      score.put("duration", "PENALTY_SHOOTOUT");
      score.set("penalties", goalsJson(penalties));
      home += penalties.home();
      away += penalties.away();
    } else {
      score.put("duration", extraTime == null ? "REGULAR" : "EXTRA_TIME");
    }
    if (extraTime != null) {
      score.set("extraTime", goalsJson(extraTime));
      home += extraTime.home();
      away += extraTime.away();
    }
    if (extraTime != null || penalties != null) {
      score.set("regularTime", goalsJson(result.regularTime()));
    }
    score.putObject("fullTime").put("home", home).put("away", away);
    return score;
  }

  private static ObjectNode goalsJson(MatchResult.Goals goals) {
    return MAPPER.createObjectNode().put("home", goals.home()).put("away", goals.away());
  }

  @Test
  void rateLimitedAnswerDrainsTheBucketUntilItsRetryAfter() {
    assertThat(waitAfterRateLimited(Map.of(RETRY_AFTER, "30"))).isEqualTo(Duration.ofSeconds(30));
  }

  @Test
  void rateLimitedAnswerWithoutRetryAfterDrainsTheBucketForOneMinute() {
    assertThat(waitAfterRateLimited(Map.of())).isEqualTo(Duration.ofMinutes(1));
  }

  @ParameterizedTest
  @ValueSource(strings = {"soon", "Wed, 09 Dec 2026 12:00:00 GMT", "-5", "1234567890"})
  void rateLimitedAnswerWithRetryAfterNotInSecondsDrainsTheBucketForOneMinute(String retryAfter) {
    assertThat(waitAfterRateLimited(Map.of(RETRY_AFTER, retryAfter)))
        .isEqualTo(Duration.ofMinutes(1));
  }

  @Test
  void eachCallTakesOneTokenOfTheBucketTheCompetitionAndItsMatchesOneEach() {
    givenCompetition(PL, PREMIER_LEAGUE);
    FakeTokenBucket bucket = newBucket();

    dataProvider(API_KEY, bucket).competition(PL);

    assertThat(IntStream.range(0, QUOTA).mapToObj(_ -> bucket.take()))
        .filteredOn(Duration::isPositive)
        .hasSize(2);
  }

  private static Duration waitAfterRateLimited(Map<String, String> headers) {
    FOOTBALL_DATA.answerCompetition(PL, API_KEY, 429, RATE_LIMITED, Duration.ZERO, headers);
    FakeTokenBucket bucket = newBucket();
    failure(dataProvider(API_KEY, bucket));
    return bucket.take();
  }

  private static void answer(String code, int status, String body) {
    FOOTBALL_DATA.answerCompetition(code, API_KEY, status, body, Duration.ZERO);
  }

  private static DataProvider dataProvider(String apiKey) {
    return dataProvider(apiKey, newBucket());
  }

  private static DataProvider dataProvider(String apiKey, FakeTokenBucket bucket) {
    return new FootballDataOrgDataProvider(
        new FootballDataProperties(FOOTBALL_DATA.baseUrl(), apiKey, TIMEOUT, TIMEOUT),
        bucket,
        new FootballDataQuotaProperties(QUOTA, Duration.ofMinutes(2)));
  }

  private static FakeTokenBucket newBucket() {
    return new FakeTokenBucket(new FakeClock(), QUOTA, Duration.ofMinutes(1));
  }

  private static String failure(DataProvider dataProvider) {
    return catchThrowableOfType(DataProviderFailure.class, () -> dataProvider.competition(PL))
        .failure();
  }
}
