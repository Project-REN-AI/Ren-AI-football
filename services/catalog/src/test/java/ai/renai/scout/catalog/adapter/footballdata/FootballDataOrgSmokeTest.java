// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("smoke")
class FootballDataOrgSmokeTest {

  private static final URI FOOTBALL_DATA_ORG = URI.create("https://api.football-data.org/v4");

  @Test
  void translatesThePremierLeagueThatFootballDataOrgDescribes() {
    FootballDataOrgDataProvider dataProvider =
        new FootballDataOrgDataProvider(
            new FootballDataProperties(
                FOOTBALL_DATA_ORG,
                System.getenv().getOrDefault("FOOTBALL_DATA_API_KEY", ""),
                Duration.ofSeconds(10),
                Duration.ofSeconds(30)));

    assertThat(dataProvider.competition("PL"))
        .isEqualTo(
            new ProvidedCompetition(
                new ExternalReference(FootballDataOrgDataProvider.DATA_PROVIDER, "2021"),
                "Premier League",
                "England"));
  }
}
