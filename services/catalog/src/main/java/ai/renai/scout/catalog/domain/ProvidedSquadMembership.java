// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import org.jspecify.annotations.Nullable;

/**
 * A {@link SquadMembership} as a Data Provider describes it, of the {@code player} in the squad of
 * a team of a match, with the {@code shirtNumber} and the {@code position} when the Data Provider
 * gives them.
 */
public record ProvidedSquadMembership(
    ProvidedPlayer player, @Nullable Integer shirtNumber, @Nullable String position) {

  /**
   * Accepts only a {@code shirtNumber}, when there is one, that is not negative and a {@code
   * position}, when there is one, that is not blank.
   *
   * @throws IllegalArgumentException if {@code shirtNumber} is negative or {@code position} is
   *     blank
   */
  public ProvidedSquadMembership {
    if (shirtNumber != null && shirtNumber < 0) {
      throw new IllegalArgumentException(
          "player " + player.reference().id() + " has a negative shirt number: " + shirtNumber);
    }
    if (position != null && position.isBlank()) {
      throw new IllegalArgumentException(
          "player " + player.reference().id() + " has a blank position");
    }
  }
}
