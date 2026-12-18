// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Instant;
import java.time.LocalDate;

/**
 * A {@link Match} as the Raw Records of an Ingestion Batch describe it, already in the vocabulary
 * of the catalog: the local {@code date} it is played on, the instant it {@code startsAt}, the
 * {@code homeTeam} and the {@code awayTeam}, and the first and the last dates of the matches of its
 * edition, {@code seasonStart} and {@code seasonEnd}.
 */
public record RawMatch(
    LocalDate date,
    Instant startsAt,
    ProvidedTeam homeTeam,
    ProvidedTeam awayTeam,
    LocalDate seasonStart,
    LocalDate seasonEnd) {

  /**
   * Accepts only a {@code date} within the edition, from {@code seasonStart} to {@code seasonEnd}.
   *
   * @throws IllegalArgumentException if {@code date} is outside the edition
   */
  public RawMatch {
    if (date.isBefore(seasonStart) || date.isAfter(seasonEnd)) {
      throw new IllegalArgumentException(
          "match on " + date + " is outside its edition, " + seasonStart + " to " + seasonEnd);
    }
  }
}
