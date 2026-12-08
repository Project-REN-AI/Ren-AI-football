// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.domain;

import java.util.List;

/** Port that keeps greeting messages, every one of them, in the order they were saved. */
public interface GreetingStore {

  /** Keeps {@code message} after every message saved before it, duplicates included. */
  void save(String message);

  /** Returns every saved message in save order. */
  List<String> messages();
}
