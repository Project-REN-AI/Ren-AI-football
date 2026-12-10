// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.CatalogCache.Hit;
import ai.renai.scout.catalog.domain.CatalogCache.Miss;
import ai.renai.scout.catalog.domain.CatalogCache.Owner;
import ai.renai.scout.catalog.domain.CatalogChanged.Entity;
import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeClock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CatalogChangedHandlerTest {

  private static final UUID PLAYER = UUID.fromString("01900000-0000-7000-8000-000000000041");
  private static final UUID SEASON = UUID.fromString("01900000-0000-7000-8000-000000000011");
  private static final UUID COMPETITION = UUID.fromString("01900000-0000-7000-8000-000000000001");
  private static final UUID OTHER_SEASON = UUID.fromString("01900000-0000-7000-8000-000000000012");
  private static final String READ = "/read";
  private static final String CACHED = "{}";

  private final FakeCatalogCache cache = new FakeCatalogCache(new FakeClock());
  private final CatalogChangedHandler handler = new CatalogChangedHandler(cache);

  @Test
  void changeEvictsTheEntityItsSeasonItsCompetitionAndTheListingOfCompetitions() {
    List<Owner> stale =
        List.of(
            Owner.of(Entity.PLAYER, PLAYER),
            Owner.of(Entity.SEASON, SEASON),
            Owner.of(Entity.COMPETITION, COMPETITION),
            Owner.competitions());
    stale.forEach(this::cacheReadOf);
    cacheReadOf(Owner.of(Entity.SEASON, OTHER_SEASON));

    handler.handle(List.of(new CatalogChanged(Entity.PLAYER, PLAYER, SEASON, COMPETITION)));

    assertThat(
            List.of(
                stale.stream().allMatch(owner -> cache.lookup(owner, READ) instanceof Miss),
                cache.lookup(Owner.of(Entity.SEASON, OTHER_SEASON), READ)))
        .containsExactly(true, new Hit(CACHED));
  }

  @Test
  void noChangeEvictsNothing() {
    cacheReadOf(Owner.competitions());

    handler.handle(List.of());

    assertThat(cache.lookup(Owner.competitions(), READ)).isEqualTo(new Hit(CACHED));
  }

  private void cacheReadOf(Owner owner) {
    cache.fill((Miss) cache.lookup(owner, READ), CACHED);
  }
}
