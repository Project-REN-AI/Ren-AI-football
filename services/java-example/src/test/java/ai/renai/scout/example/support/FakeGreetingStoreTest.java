// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.support;

import ai.renai.scout.example.domain.GreetingStore;

class FakeGreetingStoreTest extends GreetingStoreContract {

  @Override
  protected GreetingStore newGreetingStore() {
    return new FakeGreetingStore();
  }
}
