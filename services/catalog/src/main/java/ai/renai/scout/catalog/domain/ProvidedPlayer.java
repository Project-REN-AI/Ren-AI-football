// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/**
 * A {@link Player} as a Data Provider describes it: its {@code reference} in the Data Provider, the
 * {@code name} the Data Provider gives it now and the {@code dateOfBirth} and the {@code
 * nationality} when the Data Provider gives them.
 */
public record ProvidedPlayer(
    ExternalReference reference,
    String name,
    @Nullable LocalDate dateOfBirth,
    @Nullable String nationality) {

  /**
   * Accepts only a {@code name} that is not blank and a {@code nationality}, when there is one,
   * that is not blank.
   *
   * @throws IllegalArgumentException if {@code name} or {@code nationality} is blank
   */
  public ProvidedPlayer {
    if (name.isBlank()) {
      throw new IllegalArgumentException(
          "player " + reference.dataProvider() + "/" + reference.id() + " has a blank name");
    }
    if (nationality != null && nationality.isBlank()) {
      throw new IllegalArgumentException(
          "player " + reference.dataProvider() + "/" + reference.id() + " has a blank nationality");
    }
  }
}
