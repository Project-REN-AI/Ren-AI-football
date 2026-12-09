// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.LocalDate;
import java.util.UUID;

/**
 * One edition of the {@link Competition} with the id {@code competition}, from {@code startDate} to
 * {@code endDate}, identified by the Ren Football {@code id}.
 */
public record Season(UUID id, UUID competition, LocalDate startDate, LocalDate endDate) {

  private static final int YEARS_PER_CENTURY = 100;

  /**
   * Accepts only an {@code endDate} that is not before {@code startDate}.
   *
   * @throws IllegalArgumentException if {@code endDate} is before {@code startDate}
   */
  public Season {
    if (endDate.isBefore(startDate)) {
      throw new IllegalArgumentException(
          "season " + id + " ends before it starts: " + startDate + " to " + endDate);
    }
  }

  /**
   * Returns the label of the season: the year it is played in, such as {@code 2026}, or, when it
   * spans more than one year, the year it starts and the last two digits of the year it ends, such
   * as {@code 2025/26}.
   */
  public String label() {
    int start = startDate.getYear();
    int end = endDate.getYear();
    return start == end
        ? String.valueOf(start)
        : "%d/%02d".formatted(start, end % YEARS_PER_CENTURY);
  }
}
