// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.ingestion;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.MappedSeason;
import ai.renai.scout.catalog.domain.SourceEdition;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The {@code match-link.*} configuration of the Match Link: the {@code editions} of the StatsBomb
 * Open Data it maps, each to the season of a competition of the catalog, and how it {@code retry}s
 * reading the Raw Records.
 */
@ConfigurationProperties("match-link")
public record MatchLinkProperties(@DefaultValue List<Edition> editions, @DefaultValue Retry retry) {

  /**
   * Returns the season each edition maps to.
   *
   * @throws IllegalStateException if an edition is mapped more than once
   */
  public Map<SourceEdition, MappedSeason> mappedSeasons() {
    Map<SourceEdition, MappedSeason> mapped = new HashMap<>();
    for (Edition edition : editions) {
      SourceEdition source =
          new SourceEdition(
              reference(edition.statsbombCompetition()), reference(edition.statsbombSeason()));
      if (mapped.put(source, new MappedSeason(edition.competition(), edition.year())) != null) {
        throw new IllegalStateException("match-link.editions maps " + source + " more than once");
      }
    }
    return mapped;
  }

  private static ExternalReference reference(long id) {
    return new ExternalReference(StatsBombMatches.DATA_PROVIDER, String.valueOf(id));
  }

  /**
   * The first wait, {@code initialBackoff}, before reading the Raw Records of a batch again; each
   * next one is twice as long.
   */
  public record Retry(@DefaultValue("PT1S") Duration initialBackoff) {

    /**
     * Accepts only a positive {@code initialBackoff}.
     *
     * @throws IllegalArgumentException if {@code initialBackoff} is not positive
     */
    public Retry {
      if (!initialBackoff.isPositive()) {
        throw new IllegalArgumentException(
            "match-link.retry.initial-backoff must be positive, not " + initialBackoff);
      }
    }
  }

  /**
   * One edition of the StatsBomb Open Data, by the ids of its competition and season there, mapped
   * to the season of the competition with the code {@code competition} that starts in {@code year}.
   */
  public record Edition(
      long statsbombCompetition, long statsbombSeason, String competition, int year) {}
}
