// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ai.renai.scout.catalog.domain.DataProvider;
import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.support.DataProviderContract;
import ai.renai.scout.catalog.support.FootballDataOrgWireMock;
import java.time.Duration;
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
  private static final FootballDataOrgWireMock FOOTBALL_DATA = new FootballDataOrgWireMock();

  @Container static final GenericContainer<?> CONTAINER = FOOTBALL_DATA.container();

  @BeforeEach
  void startEmpty() {
    FOOTBALL_DATA.reset();
    FOOTBALL_DATA.rejectKeysOtherThan(API_KEY);
  }

  @Override
  protected void givenCompetition(String code, ProvidedCompetition competition) {
    answer(
        code,
        200,
        """
        {
          "area": {"id": 2072, "name": "%s", "code": "ENG"},
          "id": %s,
          "name": "%s",
          "code": "%s",
          "type": "LEAGUE",
          "plan": "TIER_ONE"
        }
        """
            .formatted(competition.area(), competition.reference().id(), competition.name(), code));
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

  private static void answer(String code, int status, String body) {
    FOOTBALL_DATA.answerCompetition(code, API_KEY, status, body, Duration.ZERO);
  }

  private static DataProvider dataProvider(String apiKey) {
    return new FootballDataOrgDataProvider(
        new FootballDataProperties(FOOTBALL_DATA.baseUrl(), apiKey, TIMEOUT, TIMEOUT));
  }

  private static String failure(DataProvider dataProvider) {
    return catchThrowableOfType(DataProviderFailure.class, () -> dataProvider.competition(PL))
        .failure();
  }
}
