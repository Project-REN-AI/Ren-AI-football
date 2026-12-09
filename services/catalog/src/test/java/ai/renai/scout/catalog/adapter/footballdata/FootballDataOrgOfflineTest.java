// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeTokenBucket;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FootballDataOrgOfflineTest {

  private static final URI NOTHING_LISTENS = URI.create("http://127.0.0.1:9/v4");
  private static final Duration TIMEOUT = Duration.ofSeconds(1);

  @ParameterizedTest
  @ValueSource(strings = {"", " "})
  void failsWithMissingCredentialsInsteadOfCallingTheDataProvider(String apiKey) {
    assertThat(failure(apiKey)).isEqualTo("missing-credentials");
  }

  @ParameterizedTest
  @ValueSource(strings = {"test-key\n", "test-key\r\n"})
  void failsWithInvalidConfigurationForKeyThatCannotBeSentAsHeader(String apiKey) {
    assertThat(failure(apiKey)).isEqualTo("invalid-configuration");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "secret-key\n",
        "secret-key\r\n",
        "secret\tkey",
        "secret-key\u200b",
        "\ufeffsecret-key",
        "secret-key\u2028",
        "secret key"
      })
  void neverCarriesTheKeyInTheFailureNorItsCauses(String apiKey) {
    FootballDataOrgDataProvider dataProvider =
        new FootballDataOrgDataProvider(
            new FootballDataProperties(NOTHING_LISTENS, apiKey, TIMEOUT, TIMEOUT),
            new FakeTokenBucket(new FakeClock(), 10, Duration.ofMinutes(1)),
            new FootballDataQuotaProperties(10, Duration.ofMinutes(2)),
            QuickResilience.properties());

    DataProviderFailure failure =
        catchThrowableOfType(DataProviderFailure.class, () -> dataProvider.competition("PL"));

    StringWriter trace = new StringWriter();
    failure.printStackTrace(new PrintWriter(trace));
    assertThat(trace.toString()).doesNotContain("secret");
  }

  @ParameterizedTest
  @ValueSource(strings = {"P L", "PL?x=|"})
  void failsWithInvalidConfigurationForCodeThatCannotBeInTheUrl(String code) {
    assertThat(failure("test-key", code)).isEqualTo("invalid-configuration");
  }

  private static String failure(String apiKey) {
    return failure(apiKey, "PL");
  }

  private static String failure(String apiKey, String code) {
    FootballDataOrgDataProvider dataProvider =
        new FootballDataOrgDataProvider(
            new FootballDataProperties(NOTHING_LISTENS, apiKey, TIMEOUT, TIMEOUT),
            new FakeTokenBucket(new FakeClock(), 10, Duration.ofMinutes(1)),
            new FootballDataQuotaProperties(10, Duration.ofMinutes(2)),
            QuickResilience.properties());
    return catchThrowableOfType(DataProviderFailure.class, () -> dataProvider.competition(code))
        .failure();
  }
}
