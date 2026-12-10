// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import ai.renai.scout.catalog.domain.CatalogCache.Owner;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Handles each {@link CatalogChanged} inside the service, once its change is committed: it evicts
 * from the {@link CatalogCache} the reads of the entity, of the season and the competition it
 * belongs to, and of the listing of every competition. See ADR-0025.
 */
public final class CatalogChangedHandler {

  private final CatalogCache cache;

  /** Creates the handler that evicts from {@code cache}. */
  public CatalogChangedHandler(CatalogCache cache) {
    this.cache = cache;
  }

  /**
   * Evicts, in one go, the reads that {@code changes} made stale; evicts nothing when there is no
   * change.
   */
  public void handle(Collection<CatalogChanged> changes) {
    if (changes.isEmpty()) {
      return;
    }
    Set<Owner> stale = new HashSet<>();
    stale.add(Owner.competitions());
    for (CatalogChanged change : changes) {
      stale.add(Owner.of(change.entity(), change.id()));
      addOwner(stale, CatalogChanged.Entity.SEASON, change.season());
      addOwner(stale, CatalogChanged.Entity.COMPETITION, change.competition());
    }
    cache.evict(stale);
  }

  private static void addOwner(Set<Owner> owners, CatalogChanged.Entity entity, @Nullable UUID id) {
    if (id != null) {
      owners.add(Owner.of(entity, id));
    }
  }
}
