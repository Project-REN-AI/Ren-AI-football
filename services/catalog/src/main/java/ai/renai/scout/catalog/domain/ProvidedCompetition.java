// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.List;

/**
 * A Competition as a Data Provider describes it, already in the vocabulary of the catalog: its
 * {@code reference} in that Data Provider, its {@code name}, its {@code area}, the {@code seasons}
 * the Data Provider lists for it and the {@code matches} it sends of those seasons.
 */
public record ProvidedCompetition(
    ExternalReference reference,
    String name,
    String area,
    List<ProvidedSeason> seasons,
    List<ProvidedMatch> matches) {

  /** Copies {@code seasons} and {@code matches}, so the record never changes. */
  public ProvidedCompetition {
    seasons = List.copyOf(seasons);
    matches = List.copyOf(matches);
  }
}
