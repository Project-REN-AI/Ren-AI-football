// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.CatalogCache;
import ai.renai.scout.catalog.domain.CatalogCache.Hit;
import ai.renai.scout.catalog.domain.CatalogCache.Lookup;
import ai.renai.scout.catalog.domain.CatalogCache.Miss;
import ai.renai.scout.catalog.domain.CatalogCache.Owner;
import ai.renai.scout.catalog.domain.CatalogChanged.Entity;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link CatalogCache} keeps. A concrete subclass runs it against one
 * implementation: {@link #newCache(Duration)} returns an empty cache that no other test shares, and
 * {@link #eventually} lets the time of that cache pass.
 */
public abstract class CatalogCacheContract {

  private static final Owner COMPETITION =
      Owner.of(Entity.COMPETITION, UUID.fromString("01900000-0000-7000-8000-000000000001"));
  private static final Owner SEASON =
      Owner.of(Entity.SEASON, UUID.fromString("01900000-0000-7000-8000-000000000011"));
  private static final Owner MATCH =
      Owner.of(Entity.MATCH, UUID.fromString("01900000-0000-7000-8000-000000000021"));
  private static final String ONE = "/competitions/01900000-0000-7000-8000-000000000001";
  private static final String SEASONS = ONE + "/seasons?limit=50&offset=0";
  private static final String BODY = "{\"name\":\"Premier League\"}";
  private static final String NEWER_BODY = "{\"name\":\"Premier League 2\"}";

  private static final Duration TTL = Duration.ofSeconds(1);

  /**
   * Returns an empty cache that no other test shares, whose values expire {@code ttl} after their
   * fill.
   */
  protected abstract CatalogCache newCache(Duration ttl);

  /**
   * Lets up to {@code duration} pass for the cache, checking {@code condition} as it passes, and
   * returns whether it held at some point, polling with a deadline where the time of the cache
   * cannot be advanced by hand.
   */
  protected abstract boolean eventually(Duration duration, BooleanSupplier condition);

  private CatalogCache newDailyCache() {
    return newCache(Duration.ofHours(24));
  }

  @Test
  void keyNeverFilledMisses() {
    assertThat(newDailyCache().lookup(COMPETITION, ONE)).isInstanceOf(Miss.class);
  }

  @Test
  void filledKeyHitsWithItsValue() {
    CatalogCache cache = newDailyCache();

    cache.fill(miss(cache, COMPETITION, ONE), BODY);

    assertThat(cache.lookup(COMPETITION, ONE)).isEqualTo(new Hit(BODY));
  }

  @Test
  void sameKeyOfAnotherOwnerIsApart() {
    CatalogCache cache = newDailyCache();

    cache.fill(miss(cache, COMPETITION, ONE), BODY);

    assertThat(cache.lookup(SEASON, ONE)).isInstanceOf(Miss.class);
  }

  @Test
  void evictionRemovesEveryKeyOfTheOwnerAndKeepsTheOtherOwners() {
    CatalogCache cache = newDailyCache();
    cache.fill(miss(cache, COMPETITION, ONE), BODY);
    cache.fill(miss(cache, COMPETITION, SEASONS), BODY);
    cache.fill(miss(cache, SEASON, ONE), BODY);

    cache.evict(Set.of(COMPETITION));

    assertThat(
            List.of(
                cache.lookup(COMPETITION, ONE) instanceof Miss,
                cache.lookup(COMPETITION, SEASONS) instanceof Miss,
                cache.lookup(SEASON, ONE)))
        .containsExactly(true, true, new Hit(BODY));
  }

  @Test
  void evictionRemovesTheKeysOfEachOwnerItNames() {
    CatalogCache cache = newDailyCache();
    cache.fill(miss(cache, COMPETITION, ONE), BODY);
    cache.fill(miss(cache, SEASON, ONE), BODY);
    cache.fill(miss(cache, Owner.competitions(), ONE), BODY);

    cache.evict(Set.of(COMPETITION, SEASON, MATCH, Owner.competitions()));

    assertThat(
            List.of(
                cache.lookup(COMPETITION, ONE),
                cache.lookup(SEASON, ONE),
                cache.lookup(Owner.competitions(), ONE)))
        .allMatch(Miss.class::isInstance);
  }

  @Test
  void missTakenBeforeTheEvictionOfItsOwnerFillsNothing() {
    CatalogCache cache = newDailyCache();
    Miss before = miss(cache, COMPETITION, ONE);

    cache.evict(Set.of(COMPETITION));
    cache.fill(before, BODY);

    assertThat(cache.lookup(COMPETITION, ONE)).isInstanceOf(Miss.class);
  }

  @Test
  void missTakenAfterTheEvictionFillsTheValue() {
    CatalogCache cache = newDailyCache();
    cache.fill(miss(cache, COMPETITION, ONE), BODY);
    cache.evict(Set.of(COMPETITION));

    cache.fill(miss(cache, COMPETITION, ONE), NEWER_BODY);

    assertThat(cache.lookup(COMPETITION, ONE)).isEqualTo(new Hit(NEWER_BODY));
  }

  @Test
  void evictionOfAnotherOwnerKeepsTheMissFillable() {
    CatalogCache cache = newDailyCache();
    Miss before = miss(cache, COMPETITION, ONE);

    cache.evict(Set.of(SEASON));
    cache.fill(before, BODY);

    assertThat(cache.lookup(COMPETITION, ONE)).isEqualTo(new Hit(BODY));
  }

  @Test
  void valueExpiresOnceTheTtlPassesWithoutEviction() {
    CatalogCache cache = newCache(TTL);
    cache.fill(miss(cache, COMPETITION, ONE), BODY);

    assertThat(eventually(TTL, () -> cache.lookup(COMPETITION, ONE) instanceof Miss)).isTrue();
  }

  @Test
  void evictionOfNoOwnerKeepsEveryKey() {
    CatalogCache cache = newDailyCache();
    cache.fill(miss(cache, COMPETITION, ONE), BODY);

    cache.evict(Set.of());

    assertThat(cache.lookup(COMPETITION, ONE)).isEqualTo(new Hit(BODY));
  }

  private static Miss miss(CatalogCache cache, Owner owner, String key) {
    Lookup lookup = cache.lookup(owner, key);
    assertThat(lookup).isInstanceOf(Miss.class);
    return (Miss) lookup;
  }
}
