// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.CatalogStore;

class FakeCatalogStoreTest extends CatalogStoreContract {

  @Override
  protected CatalogStore newCatalogStore() {
    return new FakeCatalogStore();
  }
}
