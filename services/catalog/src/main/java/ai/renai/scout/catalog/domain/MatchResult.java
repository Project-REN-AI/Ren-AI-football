// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import org.jspecify.annotations.Nullable;

/**
 * The final result of a {@link Match} as the Data Provider reports it, never derived from Match
 * Events: the goals of {@code regularTime}, those of {@code extraTime} when the match had it, and
 * the {@code penalties} of the shoot-out when there was one.
 */
public record MatchResult(Goals regularTime, @Nullable Goals extraTime, @Nullable Goals penalties) {

  /** How many goals the home team and the away team scored in one part of the match. */
  public record Goals(int home, int away) {

    /**
     * Accepts only counts that are not negative.
     *
     * @throws IllegalArgumentException if {@code home} or {@code away} is negative
     */
    public Goals {
      if (home < 0 || away < 0) {
        throw new IllegalArgumentException("goals must not be negative, got " + home + "-" + away);
      }
    }
  }
}
