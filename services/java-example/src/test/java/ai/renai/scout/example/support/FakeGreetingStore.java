// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.support;

import ai.renai.scout.example.domain.GreetingStore;
import java.util.ArrayList;
import java.util.List;

/** In-memory {@link GreetingStore} keeping every saved message in save order. */
public final class FakeGreetingStore implements GreetingStore {

  private final List<String> saved = new ArrayList<>();

  @Override
  public void save(String message) {
    saved.add(message);
  }

  @Override
  public List<String> messages() {
    return List.copyOf(saved);
  }
}
