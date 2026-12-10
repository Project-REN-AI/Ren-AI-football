// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.EnumMap;
import java.util.Map;

/**
 * What the purge of {@code dataProvider} did: how many entities of each kind it {@code deleted},
 * and how many it {@code unlinked}, kept without the reference of that Data Provider. Each kind of
 * entity has a count, zero when the purge did nothing to it.
 */
public record PurgeOutcome(
    String dataProvider,
    Map<CatalogChanged.Entity, Integer> deleted,
    Map<CatalogChanged.Entity, Integer> unlinked) {

  /** Keeps a copy of {@code deleted} and {@code unlinked} with a count for each kind of entity. */
  public PurgeOutcome {
    deleted = everyEntity(deleted);
    unlinked = everyEntity(unlinked);
  }

  private static Map<CatalogChanged.Entity, Integer> everyEntity(
      Map<CatalogChanged.Entity, Integer> counts) {
    Map<CatalogChanged.Entity, Integer> every = new EnumMap<>(CatalogChanged.Entity.class);
    for (CatalogChanged.Entity entity : CatalogChanged.Entity.values()) {
      every.put(entity, counts.getOrDefault(entity, 0));
    }
    return Map.copyOf(every);
  }
}
