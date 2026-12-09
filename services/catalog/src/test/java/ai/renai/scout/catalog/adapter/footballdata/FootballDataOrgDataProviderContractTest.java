// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.domain.DataProvider;
import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.domain.DataProviderUnavailableError;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.support.DataProviderContract;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeTokenBucket;
import ai.renai.scout.catalog.support.FootballDataOrgWireMock;
import ai.renai.scout.catalog.support.FootballDataOrgWireMock.Answer;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.IntStream;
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

@Tag("integration")
@Testcontainers
@Execution(ExecutionMode.SAME_THREAD)
class FootballDataOrgDataProviderContractTest extends DataProviderContract {

  private static final String API_KEY = "test-key";
  private static final String PL = "PL";
  private static final Duration TIMEOUT = Duration.ofSeconds(1);
  private static final int QUOTA = 10;
  private static final String RETRY_AFTER = "Retry-After";
  private static final String RATE_LIMITED = "{\"message\": \"You reached your request limit.\"}";
  private static final String DOWN = "DOWN";
  private static final String SERVER_DOWN = "{\"message\": \"The server is down.\"}";
  private static final Instant START = Instant.parse("2026-12-09T12:00:00Z");
  private static final Duration CIRCUIT_DEADLINE = QuickResilience.OPEN_FOR.multipliedBy(10);
  private static final FootballDataOrgWireMock FOOTBALL_DATA = new FootballDataOrgWireMock();

  @Container static final GenericContainer<?> CONTAINER = FOOTBALL_DATA.container();

  private final FakeClock clock = new FakeClock(START);

  @BeforeEach
  void startEmpty() {
    FOOTBALL_DATA.reset();
    FOOTBALL_DATA.rejectKeysOtherThan(API_KEY);
  }

  @Override
  protected void givenCompetition(String code, ProvidedCompetition competition) {
    answer(code, 200, body(code, competition));
  }

  private static String body(String code, ProvidedCompetition competition) {
    return """
    {
      "area": {"id": 2072, "name": "%s", "code": "ENG"},
      "id": %s,
      "name": "%s",
      "code": "%s",
      "type": "LEAGUE",
      "plan": "TIER_ONE"
    }
    """
        .formatted(competition.area(), competition.reference().id(), competition.name(), code);
  }

  @Override
  protected DataProvider newDataProvider() {
    return dataProvider(API_KEY);
  }

  @Override
  protected void openCircuit(DataProvider dataProvider) {
    answer(DOWN, 503, SERVER_DOWN);
    var _ = catchThrowable(() -> dataProvider.competition(DOWN));
  }

  @Test
  void retriesServerErrorsUntilTheDataProviderAnswers() {
    inTurn(Answer.of(503, SERVER_DOWN), Answer.of(500, SERVER_DOWN), premierLeague());

    assertThat(newDataProvider().competition(PL)).isEqualTo(PREMIER_LEAGUE);
  }

  @Test
  void retriesTimeoutUntilTheDataProviderAnswers() {
    inTurn(new Answer(200, "{}", TIMEOUT.multipliedBy(3), Map.of()), premierLeague());

    assertThat(newDataProvider().competition(PL)).isEqualTo(PREMIER_LEAGUE);
  }

  @Test
  void failsWithTheLastFailureAfterFourAttempts() {
    inTurn(
        Answer.of(503, SERVER_DOWN),
        Answer.of(503, SERVER_DOWN),
        Answer.of(503, SERVER_DOWN),
        Answer.of(500, SERVER_DOWN),
        premierLeague());

    assertThat(failure(newDataProvider())).isEqualTo("server-error");
  }

  @ParameterizedTest
  @CsvSource({
    "400, invalid-credentials",
    "401, access-denied",
    "403, access-denied",
    "404, unknown-competition",
    "409, unexpected-status"
  })
  void doesNotRetryClientErrorsOtherThanRateLimited(int status, String failure) {
    inTurn(Answer.of(status, "{\"message\": \"written by the test\"}"), premierLeague());

    assertThat(failure(newDataProvider())).isEqualTo(failure);
  }

  @Test
  void retriesRateLimitedOnceItsRetryAfterHasPassed() {
    inTurn(
        new Answer(429, RATE_LIMITED, Duration.ZERO, Map.of(RETRY_AFTER, "30")), premierLeague());

    ProvidedCompetition competition = newDataProvider().competition(PL);

    assertThat(List.of(competition, clock.now()))
        .containsExactly(PREMIER_LEAGUE, START.plusSeconds(30));
  }

  @Test
  void eachAttemptTakesOneTokenOfTheBucket() {
    inTurn(Answer.of(503, SERVER_DOWN), premierLeague());
    FakeTokenBucket bucket = newBucket();

    dataProvider(API_KEY, bucket).competition(PL);

    assertThat(IntStream.range(0, QUOTA).mapToObj(_ -> bucket.take()))
        .filteredOn(Duration::isPositive)
        .hasSize(2);
  }

  @Test
  void closesTheCircuitWhenTheCallWhileHalfOpenSucceeds() {
    givenCompetition(PL, PREMIER_LEAGUE);
    DataProvider dataProvider = newDataProvider();
    openCircuit(dataProvider);

    ProvidedCompetition competition =
        await()
            .atMost(CIRCUIT_DEADLINE)
            .ignoreException(DataProviderUnavailableError.class)
            .until(() -> dataProvider.competition(PL), Objects::nonNull);

    assertThat(List.of(competition, dataProvider.acceptsCalls()))
        .containsExactly(PREMIER_LEAGUE, true);
  }

  @Test
  void opensTheCircuitAgainWhenTheCallWhileHalfOpenFails() {
    DataProvider dataProvider = newDataProvider();
    openCircuit(dataProvider);
    await().atMost(CIRCUIT_DEADLINE).until(dataProvider::acceptsCalls);

    var _ = catchThrowable(() -> dataProvider.competition(DOWN));

    assertThat(dataProvider.acceptsCalls()).isFalse();
  }

  @Test
  void competitionItDoesNotKnowLeavesTheCircuitClosed() {
    DataProvider dataProvider = newDataProvider();

    for (int call = 0; call < QuickResilience.CIRCUIT_WINDOW; call++) {
      var _ = catchThrowable(() -> dataProvider.competition("XYZ"));
    }

    assertThat(dataProvider.acceptsCalls()).isTrue();
  }

  @Test
  void failsWithInvalidCredentialsWhenTheKeyIsNotTheOneTheDataProviderKnows() {
    givenCompetition(PL, PREMIER_LEAGUE);

    assertThat(failure(dataProvider("another-key"))).isEqualTo("invalid-credentials");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"area\": {\"name\": \"England\"}, \"name\": \"Premier League\"}",
        "{\"area\": {\"name\": \"England\"}, \"id\": \"2021\", \"name\": \"Premier League\"}",
        "{\"area\": {\"name\": \"England\"}, \"id\": 2021}",
        "{\"area\": {\"name\": \"England\"}, \"id\": 2021, \"name\": \" \"}",
        "{\"area\": {\"name\": \"England\"}, \"id\": 2021, \"name\": null}",
        "{\"id\": 2021, \"name\": \"Premier League\"}",
        "{\"area\": {}, \"id\": 2021, \"name\": \"Premier League\"}",
        "{\"area\": {\"name\": 7}, \"id\": 2021, \"name\": \"Premier League\"}",
        "[]",
        "not json"
      })
  void failsWithInvalidResponseInsteadOfInventingWhatTheAnswerLacks(String body) {
    answer(PL, 200, body);

    assertThat(failure(newDataProvider())).isEqualTo("invalid-response");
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
  void eachCallTakesOneTokenOfTheBucket() {
    givenCompetition(PL, PREMIER_LEAGUE);
    FakeTokenBucket bucket = newBucket();

    dataProvider(API_KEY, bucket).competition(PL);

    assertThat(IntStream.range(0, QUOTA).mapToObj(_ -> bucket.take()))
        .filteredOn(Duration::isPositive)
        .hasSize(1);
  }

  private Duration waitAfterRateLimited(Map<String, String> headers) {
    FOOTBALL_DATA.answerCompetition(PL, API_KEY, 429, RATE_LIMITED, Duration.ZERO, headers);
    FakeTokenBucket bucket = newBucket();
    failure(dataProvider(API_KEY, bucket));
    return bucket.take();
  }

  private static Answer premierLeague() {
    return Answer.of(200, body(PL, PREMIER_LEAGUE));
  }

  private static void inTurn(Answer... answers) {
    FOOTBALL_DATA.answerCompetitionInTurn(PL, API_KEY, List.of(answers));
  }

  private static void answer(String code, int status, String body) {
    FOOTBALL_DATA.answerCompetition(code, API_KEY, status, body, Duration.ZERO);
  }

  private DataProvider dataProvider(String apiKey) {
    return dataProvider(apiKey, newBucket());
  }

  private DataProvider dataProvider(String apiKey, FakeTokenBucket bucket) {
    return new FootballDataOrgDataProvider(
        new FootballDataProperties(FOOTBALL_DATA.baseUrl(), apiKey, TIMEOUT, TIMEOUT),
        bucket,
        new FootballDataQuotaProperties(QUOTA, Duration.ofMinutes(2)),
        QuickResilience.properties(),
        clock::advance);
  }

  private FakeTokenBucket newBucket() {
    return new FakeTokenBucket(clock, QUOTA, Duration.ofMinutes(1));
  }

  private String failure(DataProvider dataProvider) {
    return catchThrowableOfType(DataProviderFailure.class, () -> dataProvider.competition(PL))
        .failure();
  }
}
