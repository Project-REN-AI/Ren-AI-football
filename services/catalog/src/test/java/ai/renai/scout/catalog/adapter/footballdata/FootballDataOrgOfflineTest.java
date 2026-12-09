// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ai.renai.scout.catalog.domain.DataProviderFailure;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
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

  @Test
  void failsWithUnreachableWhenNothingAnswersAtTheBaseUrl() {
    assertThat(failure("test-key")).isEqualTo("unreachable");
  }

  private static String failure(String apiKey) {
    FootballDataOrgDataProvider dataProvider =
        new FootballDataOrgDataProvider(
            new FootballDataProperties(NOTHING_LISTENS, apiKey, TIMEOUT, TIMEOUT));
    return catchThrowableOfType(DataProviderFailure.class, () -> dataProvider.competition("PL"))
        .failure();
  }
}
