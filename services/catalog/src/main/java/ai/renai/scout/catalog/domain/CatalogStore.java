// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.Optional;
import java.util.UUID;

/**
 * Port that keeps the catalog: each {@link Competition} with one {@link ExternalReference} per Data
 * Provider that knows it.
 */
public interface CatalogStore {

  /**
   * Keeps {@code competition}, replacing the name and area saved before under its id, and links
   * {@code reference} to it. Either both changes are kept or neither is.
   *
   * @throws IllegalStateException if {@code reference} is linked to another competition, or the
   *     competition already has another reference in the same Data Provider
   */
  void saveCompetition(Competition competition, ExternalReference reference);

  /** Returns the competition saved under {@code id}, or empty when there is none. */
  Optional<Competition> competition(UUID id);

  /** Returns the competition {@code reference} is linked to, or empty when there is none. */
  Optional<Competition> competitionReferencedBy(ExternalReference reference);

  /** Returns the page {@code request} asks for of every competition, by name and then by id. */
  Page<Competition> competitions(PageRequest request);
}
