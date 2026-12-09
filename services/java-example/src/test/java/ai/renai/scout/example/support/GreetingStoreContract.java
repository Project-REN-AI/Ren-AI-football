// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.support;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.example.domain.GreetingStore;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link GreetingStore} keeps. A concrete subclass runs it against one
 * implementation by returning a new, empty store from {@link #newGreetingStore()}.
 */
public abstract class GreetingStoreContract {

  private static final String TO_REN_FOOTBALL = "Hello, Ren Football!";
  private static final String TO_REN = "Hello, Ren!";

  /** Returns a store that no test has saved into yet. */
  protected abstract GreetingStore newGreetingStore();

  @Test
  void newStoreHasNoMessages() {
    assertThat(newGreetingStore().messages()).isEmpty();
  }

  @Test
  void returnsTheMessagesInTheOrderTheyWereSaved() {
    GreetingStore store = newGreetingStore();

    store.save(TO_REN_FOOTBALL);
    store.save(TO_REN);

    assertThat(store.messages()).containsExactly(TO_REN_FOOTBALL, TO_REN);
  }

  @Test
  void keepsMessageSavedTwice() {
    GreetingStore store = newGreetingStore();

    store.save(TO_REN_FOOTBALL);
    store.save(TO_REN_FOOTBALL);

    assertThat(store.messages()).containsExactly(TO_REN_FOOTBALL, TO_REN_FOOTBALL);
  }
}
