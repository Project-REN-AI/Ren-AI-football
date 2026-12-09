// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * An athlete who plays for one or more {@link Team}s over time, identified by the Ren Football
 * {@code id}, with the {@code dateOfBirth} and the {@code nationality} when the Data Provider gives
 * them.
 */
public record Player(
    UUID id, String name, @Nullable LocalDate dateOfBirth, @Nullable String nationality) {

  /**
   * Accepts only a {@code name} that is not blank and a {@code nationality}, when there is one,
   * that is not blank.
   *
   * @throws IllegalArgumentException if {@code name} or {@code nationality} is blank
   */
  public Player {
    if (name.isBlank()) {
      throw new IllegalArgumentException("player " + id + " has a blank name");
    }
    if (nationality != null && nationality.isBlank()) {
      throw new IllegalArgumentException("player " + id + " has a blank nationality");
    }
  }
}
