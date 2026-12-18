// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Port that keeps the record of each {@link CatalogSync}. */
public interface CatalogSyncStore {

  /** Keeps {@code sync}, replacing what was saved before under its id. */
  void save(CatalogSync sync);

  /** Returns the sync saved under {@code id}, or empty when there is none. */
  Optional<CatalogSync> sync(UUID id);

  /**
   * Returns the sync that started last, the one with the greatest id among those that started at
   * the same instant, or empty when no sync was saved.
   */
  Optional<CatalogSync> latest();

  /**
   * Returns the latest instant a sync finished among those that {@code SYNCED} the competition with
   * the id {@code competition}, or empty when no finished sync did.
   */
  Optional<Instant> lastSynced(UUID competition);

  /**
   * Returns the id of the competition that the sync that started last among those that {@code
   * SYNCED} the competition with the code {@code competition} brought into the catalog, or empty
   * when no sync did.
   */
  Optional<UUID> syncedCompetition(String competition);
}
