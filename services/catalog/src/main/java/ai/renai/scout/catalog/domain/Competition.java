// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;

/**
 * A tournament with its own rules (a league, a cup or a national-team tournament), identified by
 * the Ren Football {@code id}, never by the id of a Data Provider.
 */
public record Competition(UUID id, String name, String area) {

  /**
   * Accepts only a {@code name} and an {@code area} that are not blank.
   *
   * @throws IllegalArgumentException if {@code name} or {@code area} is blank
   */
  public Competition {
    if (name.isBlank()) {
      throw new IllegalArgumentException("competition " + id + " has a blank name");
    }
    if (area.isBlank()) {
      throw new IllegalArgumentException("competition " + id + " has a blank area");
    }
  }
}
