// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.CatalogSyncStore;

class FakeCatalogSyncStoreTest extends CatalogSyncStoreContract {

  @Override
  protected CatalogSyncStore newCatalogSyncStore() {
    return new FakeCatalogSyncStore();
  }
}
