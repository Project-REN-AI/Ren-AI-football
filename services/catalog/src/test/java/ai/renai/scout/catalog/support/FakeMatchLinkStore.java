// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.MatchLink;
import ai.renai.scout.catalog.domain.MatchLinkStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** In-memory {@link MatchLinkStore}. */
public final class FakeMatchLinkStore implements MatchLinkStore {

  private static final Comparator<MatchLink> BY_LINKED_AT_THEN_ID =
      Comparator.comparing(MatchLink::linkedAt).thenComparing(link -> link.id().toString());

  private final Map<UUID, MatchLink> byId = new LinkedHashMap<>();

  @Override
  public synchronized void save(MatchLink link) {
    byId.put(link.id(), link);
  }

  @Override
  public synchronized Optional<MatchLink> current(ExternalReference match) {
    return byId.values().stream()
        .filter(link -> link.match().equals(match))
        .max(BY_LINKED_AT_THEN_ID);
  }

  /** Returns every link saved, in the order they were first saved. */
  public synchronized List<MatchLink> all() {
    return new ArrayList<>(byId.values());
  }

  /** Forgets every link, as a new store. */
  public synchronized void clear() {
    byId.clear();
  }
}
