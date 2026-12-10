// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Port to the cache-aside of the reads of the catalog, shared by every replica. Each value is kept
 * under a key and the {@link Owner} of that key, so that one eviction removes every key of an
 * owner. A value expires on its own after the TTL of the cache, as a safety net for a lost
 * eviction. A cache that cannot be reached never throws: each lookup misses and nothing is filled
 * nor evicted.
 */
public interface CatalogCache {

  /** Returns the value kept under {@code key} of {@code owner}, or the miss to fill it from. */
  Lookup lookup(Owner owner, String key);

  /**
   * Keeps {@code value} under the key of {@code miss}, unless its owner was evicted since the
   * lookup that missed, so that a value read before a change never outlives the eviction.
   */
  void fill(Miss miss, String value);

  /** Removes every key of each of {@code owners}; a miss taken before can fill nothing then. */
  void evict(Set<Owner> owners);

  /** What a lookup found: a {@link Hit} or a {@link Miss}. */
  sealed interface Lookup permits Hit, Miss {}

  /** The {@code value} kept under the key looked up. */
  record Hit(String value) implements Lookup {}

  /**
   * Nothing is kept under {@code key} of {@code owner}; {@code generation} is how many times the
   * owner had been evicted when the lookup missed, as the cache counts them.
   */
  record Miss(Owner owner, String key, long generation) implements Lookup {}

  /**
   * The entity whose change makes a key stale, or the listing of every competition, by its {@code
   * name}.
   */
  record Owner(String name) {

    private static final Owner COMPETITIONS = new Owner("competitions");

    /** Returns the owner of the keys of {@code entity} with {@code id}. */
    public static Owner of(CatalogChanged.Entity entity, UUID id) {
      return new Owner(entity.name().toLowerCase(Locale.ROOT) + ":" + id);
    }

    /** Returns the owner of the keys of the listing of every competition. */
    public static Owner competitions() {
      return COMPETITIONS;
    }
  }
}
