// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.CatalogWriteConflict;
import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.PageRequest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FakeCatalogStoreTest extends CatalogStoreContract {

  private static final Competition LIGA =
      new Competition(UUID.fromString("01900000-0000-7000-8000-000000000001"), "LaLiga", "Spain");

  @Override
  protected CatalogStore newCatalogStore() {
    return new FakeCatalogStore();
  }

  @Test
  void conflictNextGivesUpTheNextOutermostChangesBeforeRunningThem() {
    FakeCatalogStore store = new FakeCatalogStore();
    store.conflictNext(1);

    Throwable thrown =
        catchThrowable(() ->
            store.atomically(() -> {
              store.saveCompetition(LIGA, new ExternalReference("football-data", "2014"));
              return store.atomically(() -> "nested changes are not given up on their own");
            }));
    long keptAfterTheConflict = store.competitions(new PageRequest(0, 10)).total();
    String next = store.atomically(() -> "kept");

    assertThat(List.of(thrown.getClass(), keptAfterTheConflict, next))
        .containsExactly(CatalogWriteConflict.class, 0L, "kept");
  }
}
