// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.MatchLinkStore;

class FakeMatchLinkStoreTest extends MatchLinkStoreContract {

  @Override
  protected MatchLinkStore newMatchLinkStore() {
    return new FakeMatchLinkStore();
  }
}
