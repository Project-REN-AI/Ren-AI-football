// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.CatalogChanged;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.LinkedEntity;
import ai.renai.scout.catalog.domain.MatchLink;
import ai.renai.scout.catalog.domain.MatchLinkState;
import ai.renai.scout.catalog.domain.MatchLinkStore;
import ai.renai.scout.catalog.domain.Page;
import ai.renai.scout.catalog.domain.PageRequest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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

  @Override
  public synchronized Page<MatchLink> current(Optional<MatchLinkState> state, PageRequest page) {
    List<MatchLink> inForce =
        inForce()
            .filter(link -> state.map(wanted -> wanted == link.state()).orElse(true))
            .sorted(BY_LINKED_AT_THEN_ID.reversed())
            .toList();
    return new Page<>(
        inForce.stream().skip(page.offset()).limit(page.limit()).toList(), page, inForce.size());
  }

  @Override
  public synchronized Optional<MatchLink> currentOf(UUID match, String dataProvider) {
    LinkedEntity linked = new LinkedEntity(CatalogChanged.Entity.MATCH, match);
    return inForce()
        .filter(link -> link.match().dataProvider().equals(dataProvider))
        .filter(
            link -> link.state() == MatchLinkState.LINKED || link.state() == MatchLinkState.CREATED)
        .filter(link -> link.linked().contains(linked) || link.created().contains(linked))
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

  private Stream<MatchLink> inForce() {
    return byId.values().stream()
        .collect(
            Collectors.toMap(
                MatchLink::match, link -> link, BinaryOperator.maxBy(BY_LINKED_AT_THEN_ID)))
        .values()
        .stream();
  }
}
