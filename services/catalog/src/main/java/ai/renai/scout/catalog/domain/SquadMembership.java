// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The link of a {@link Player} with the {@link Team} with the id {@code team} in the {@link Season}
 * with the id {@code season}, with the {@code shirtNumber} and the {@code position} when the Data
 * Provider gives them. A player may have more than one membership in the same season.
 */
public record SquadMembership(
    Player player,
    UUID team,
    UUID season,
    @Nullable Integer shirtNumber,
    @Nullable String position) {

  /**
   * Accepts only a {@code shirtNumber}, when there is one, that is not negative and a {@code
   * position}, when there is one, that is not blank.
   *
   * @throws IllegalArgumentException if {@code shirtNumber} is negative or {@code position} is
   *     blank
   */
  public SquadMembership {
    if (shirtNumber != null && shirtNumber < 0) {
      throw new IllegalArgumentException(
          "player "
              + player.id()
              + " has a negative shirt number in team "
              + team
              + ": "
              + shirtNumber);
    }
    if (position != null && position.isBlank()) {
      throw new IllegalArgumentException(
          "player " + player.id() + " has a blank position in team " + team);
    }
  }
}
