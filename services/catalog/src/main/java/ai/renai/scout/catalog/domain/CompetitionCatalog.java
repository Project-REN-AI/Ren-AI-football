// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;

/** Reads and records the competitions of the catalog. */
public final class CompetitionCatalog {

  private final CatalogStore store;
  private final IdGenerator ids;

  /**
   * Creates the catalog kept in {@code store}, drawing the ids of new competitions from {@code
   * ids}.
   */
  public CompetitionCatalog(CatalogStore store, IdGenerator ids) {
    this.store = store;
    this.ids = ids;
  }

  /** Returns the page {@code request} asks for of every competition, by name and then by id. */
  public Page<Competition> competitions(PageRequest request) {
    return store.competitions(request);
  }

  /**
   * Returns the competition with {@code id}.
   *
   * @throws CompetitionNotFoundError if no competition has {@code id}
   */
  public Competition competition(UUID id) {
    return store.competition(id).orElseThrow(() -> new CompetitionNotFoundError(id));
  }

  /**
   * Records {@code name} and {@code area} for the competition {@code reference} identifies: the one
   * already linked to it, or a new one with the next id.
   *
   * @throws IllegalArgumentException if {@code name} or {@code area} is blank
   */
  public Competition record(ExternalReference reference, String name, String area) {
    UUID id = store.competitionReferencedBy(reference).map(Competition::id).orElseGet(ids::next);
    Competition competition = new Competition(id, name, area);
    store.saveCompetition(competition, reference);
    return competition;
  }
}
