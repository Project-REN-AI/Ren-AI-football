// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeTokenBucket;
import java.net.URI;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("smoke")
class FootballDataOrgSmokeTest {

  private static final Set<String> SOURCE_OUTAGES =
      Set.of("rate-limited", "server-error", "unreachable", "timeout");
  private static final URI FOOTBALL_DATA_ORG = URI.create("https://api.football-data.org/v4");

  @Test
  void translatesThePremierLeagueThatFootballDataOrgDescribes() {
    FootballDataOrgDataProvider dataProvider =
        new FootballDataOrgDataProvider(
            new FootballDataProperties(
                FOOTBALL_DATA_ORG,
                System.getenv().getOrDefault("FOOTBALL_DATA_API_KEY", ""),
                Duration.ofSeconds(10),
                Duration.ofSeconds(30)),
            new FakeTokenBucket(new FakeClock(), 10, Duration.ofMinutes(1)),
            new FootballDataQuotaProperties(10, Duration.ofMinutes(2)),
            QuickResilience.properties());

    ProvidedCompetition premierLeague = competition(dataProvider, "PL");

    assertThat(premierLeague)
        .returns(
            new ExternalReference(FootballDataOrgDataProvider.DATA_PROVIDER, "2021"),
            ProvidedCompetition::reference)
        .returns("Premier League", ProvidedCompetition::name)
        .returns("England", ProvidedCompetition::area)
        .satisfies(
            competition -> assertThat(competition.seasons()).isNotEmpty(),
            competition -> assertThat(competition.matches()).isNotEmpty());
  }

  private static ProvidedCompetition competition(
      FootballDataOrgDataProvider dataProvider, String code) {
    try {
      return dataProvider.competition(code);
    } catch (DataProviderFailure failure) {
      if (SOURCE_OUTAGES.contains(failure.failure())) {
        Assumptions.abort("football-data.org is out: " + failure.failure());
      }
      throw failure;
    }
  }
}
