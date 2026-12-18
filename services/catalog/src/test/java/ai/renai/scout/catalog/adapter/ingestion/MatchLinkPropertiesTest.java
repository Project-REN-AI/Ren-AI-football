// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.MappedSeason;
import ai.renai.scout.catalog.domain.SourceEdition;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MatchLinkPropertiesTest {

  private static final MatchLinkProperties.Retry RETRY =
      new MatchLinkProperties.Retry(Duration.ofSeconds(1));

  @Test
  void mapsEachStatsBombEditionToTheSeasonOfItsCompetitionCode() {
    MatchLinkProperties properties =
        new MatchLinkProperties(
            List.of(
                new MatchLinkProperties.Edition(43, 106, "WC", 2022),
                new MatchLinkProperties.Edition(11, 27, "PD", 2015)),
            RETRY);

    assertThat(properties.mappedSeasons())
        .isEqualTo(
            Map.of(
                edition("43", "106"), new MappedSeason("WC", 2022),
                edition("11", "27"), new MappedSeason("PD", 2015)));
  }

  @Test
  void refusesAnEditionMappedTwice() {
    MatchLinkProperties properties =
        new MatchLinkProperties(
            List.of(
                new MatchLinkProperties.Edition(43, 106, "WC", 2022),
                new MatchLinkProperties.Edition(43, 106, "WC", 2023)),
            RETRY);

    assertThatThrownBy(properties::mappedSeasons).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void refusesRetryWhoseFirstWaitIsNotPositive() {
    assertThatThrownBy(() -> new MatchLinkProperties.Retry(Duration.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static SourceEdition edition(String competition, String season) {
    return new SourceEdition(
        new ExternalReference("statsbomb", competition),
        new ExternalReference("statsbomb", season));
  }
}
