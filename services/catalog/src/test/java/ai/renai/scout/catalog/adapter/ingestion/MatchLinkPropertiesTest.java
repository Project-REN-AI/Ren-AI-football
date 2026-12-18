// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.MappedSeason;
import ai.renai.scout.catalog.domain.NormalizedTeamName;
import ai.renai.scout.catalog.domain.SourceEdition;
import ai.renai.scout.catalog.domain.TeamAliases;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class MatchLinkPropertiesTest {

  private static final MatchLinkProperties.Retry RETRY =
      new MatchLinkProperties.Retry(Duration.ofSeconds(1));
  private static final String SOUTH_KOREA = "South Korea";
  private static final String KOREA_REPUBLIC = "Korea Republic";

  @Test
  void mapsEachStatsBombEditionToTheSeasonOfItsCompetitionCode() {
    MatchLinkProperties properties =
        new MatchLinkProperties(
            List.of(
                new MatchLinkProperties.Edition(43, 106, "WC", 2022),
                new MatchLinkProperties.Edition(11, 27, "PD", 2015)),
            RETRY,
            List.of());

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
            RETRY,
            List.of());

    assertThatThrownBy(properties::mappedSeasons).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void refusesRetryWhoseFirstWaitIsNotPositive() {
    assertThatThrownBy(() -> new MatchLinkProperties.Retry(Duration.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void bindsEachTeamAliasByTheNormalizedStatsBombNameToTheCatalogNameAsConfigured() {
    MatchLinkProperties properties =
        bind(
            Map.of(
                "match-link.team-aliases[0].statsbomb",
                SOUTH_KOREA,
                "match-link.team-aliases[0].catalog",
                "Korea Republic FC"));

    TeamAliases aliases = properties.aliases();

    assertThat(
            List.of(
                aliases.targetOf(NormalizedTeamName.of("SOUTH KOREA")),
                aliases.targetOf(NormalizedTeamName.of(KOREA_REPUBLIC))))
        .containsExactly(Optional.of("Korea Republic FC"), Optional.empty());
  }

  @Test
  void hasNoTeamAliasWhenTheConfigurationGivesNone() {
    MatchLinkProperties properties =
        bind(Map.of("match-link.editions[0].statsbomb-competition", "43"));

    assertThat(properties.aliases()).isEqualTo(TeamAliases.none());
  }

  @Test
  void refusesTwoTeamAliasesOfTheSameNormalizedName() {
    MatchLinkProperties properties =
        new MatchLinkProperties(
            List.of(),
            RETRY,
            List.of(
                new MatchLinkProperties.TeamAlias(SOUTH_KOREA, KOREA_REPUBLIC),
                new MatchLinkProperties.TeamAlias("SOUTH KOREA FC", "Republic of Korea")));

    assertThatThrownBy(properties::aliases).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void refusesTeamAliasesWithBlankNames() {
    MatchLinkProperties blankStatsBomb =
        new MatchLinkProperties(
            List.of(), RETRY, List.of(new MatchLinkProperties.TeamAlias(" ", KOREA_REPUBLIC)));
    MatchLinkProperties missingCatalog =
        bind(Map.of("match-link.team-aliases[0].statsbomb", SOUTH_KOREA));

    assertThat(List.of(blankStatsBomb, missingCatalog))
        .allSatisfy(properties ->
            assertThatThrownBy(properties::aliases).isInstanceOf(IllegalStateException.class));
  }

  private static MatchLinkProperties bind(Map<String, String> configuration) {
    return new Binder(new MapConfigurationPropertySource(configuration))
        .bindOrCreate("match-link", MatchLinkProperties.class);
  }

  private static SourceEdition edition(String competition, String season) {
    return new SourceEdition(
        new ExternalReference("statsbomb", competition),
        new ExternalReference("statsbomb", season));
  }
}
