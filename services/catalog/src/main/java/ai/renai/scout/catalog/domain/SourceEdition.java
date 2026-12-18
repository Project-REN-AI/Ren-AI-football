// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/**
 * One edition of a Competition as a Data Provider of Match Events names it: the {@code competition}
 * and the {@code season} by their references in that Data Provider, where a season is known only
 * within its competition.
 */
public record SourceEdition(ExternalReference competition, ExternalReference season) {

  /**
   * Accepts only references of the same Data Provider.
   *
   * @throws IllegalArgumentException if {@code competition} and {@code season} are of different
   *     Data Providers
   */
  public SourceEdition {
    if (!competition.dataProvider().equals(season.dataProvider())) {
      throw new IllegalArgumentException(
          "edition of " + competition + " and " + season + " mixes data providers");
    }
  }

  /**
   * Returns the reference of the {@link Season} of this edition, unique in its Data Provider: the
   * id of the competition and the id of the season, joined by a hyphen.
   */
  public ExternalReference seasonReference() {
    return new ExternalReference(season.dataProvider(), competition.id() + "-" + season.id());
  }
}
