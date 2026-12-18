// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/**
 * The {@link Season} of the catalog that the configuration maps a {@link SourceEdition} to: the
 * season of the {@link Competition} that the Catalog Sync knows by the {@code competition} code,
 * such as {@code WC}, that starts in {@code year}.
 */
public record MappedSeason(String competition, int year) {

  /**
   * Accepts only a {@code competition} code that is not blank.
   *
   * @throws IllegalArgumentException if {@code competition} is blank
   */
  public MappedSeason {
    if (competition.isBlank()) {
      throw new IllegalArgumentException("mapped season of " + year + " has a blank competition");
    }
  }
}
