// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/**
 * A {@link Team} as a Data Provider describes it in a match: its {@code reference} in that Data
 * Provider and the {@code name} the Data Provider gives it now.
 */
public record ProvidedTeam(ExternalReference reference, String name) {

  /**
   * Accepts only a {@code name} that is not blank.
   *
   * @throws IllegalArgumentException if {@code name} is blank
   */
  public ProvidedTeam {
    if (name.isBlank()) {
      throw new IllegalArgumentException(
          "team " + reference.dataProvider() + "/" + reference.id() + " has a blank name");
    }
  }
}
