// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * One {@code name} of a {@link Team} with the period it was in force: from the instant it is in
 * force {@code since} to the instant it is in force {@code until}, excluded, or open while it is
 * the current name.
 */
public record TeamName(String name, Instant since, @Nullable Instant until) {

  /**
   * Accepts only a {@code name} that is not blank and an {@code until}, when there is one, after
   * {@code since}.
   *
   * @throws IllegalArgumentException if {@code name} is blank or {@code until} is not after {@code
   *     since}
   */
  public TeamName {
    if (name.isBlank()) {
      throw new IllegalArgumentException("team name is blank");
    }
    if (until != null && !until.isAfter(since)) {
      throw new IllegalArgumentException(
          "team name " + name + " ends at " + until + ", not after it starts at " + since);
    }
  }

  /** Returns whether the name is in force at {@code instant}. */
  public boolean inForceAt(Instant instant) {
    return !instant.isBefore(since) && (until == null || instant.isBefore(until));
  }
}
