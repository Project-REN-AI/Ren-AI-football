// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A {@link SquadMembership} seen from its {@link Player}: the {@link Team} with the id {@code team}
 * and its current name {@code teamName}, the {@link Season}, and the {@code shirtNumber} and the
 * {@code position} when the Data Provider gives them.
 */
public record PlayerSquadMembership(
    UUID team,
    String teamName,
    Season season,
    @Nullable Integer shirtNumber,
    @Nullable String position) {

  /**
   * Accepts only a {@code teamName} that is not blank, a {@code shirtNumber}, when there is one,
   * that is not negative and a {@code position}, when there is one, that is not blank.
   *
   * @throws IllegalArgumentException if {@code teamName} is blank, {@code shirtNumber} is negative
   *     or {@code position} is blank
   */
  public PlayerSquadMembership {
    if (teamName.isBlank()) {
      throw new IllegalArgumentException("team " + team + " has a blank name");
    }
    if (shirtNumber != null && shirtNumber < 0) {
      throw new IllegalArgumentException(
          "team " + team + " has a negative shirt number in season " + season.id());
    }
    if (position != null && position.isBlank()) {
      throw new IllegalArgumentException(
          "team " + team + " has a blank position in season " + season.id());
    }
  }
}
