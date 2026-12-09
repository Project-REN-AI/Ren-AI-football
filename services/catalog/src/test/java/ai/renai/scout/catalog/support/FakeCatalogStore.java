// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.Page;
import ai.renai.scout.catalog.domain.PageRequest;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** In-memory {@link CatalogStore}. */
public final class FakeCatalogStore implements CatalogStore {

  private static final Comparator<Competition> BY_NAME_THEN_ID =
      Comparator.comparing(Competition::name).thenComparing(c -> c.id().toString());

  private final Map<UUID, Competition> competitions = new HashMap<>();
  private final Map<ExternalReference, UUID> references = new HashMap<>();

  @Override
  public synchronized void saveCompetition(Competition competition, ExternalReference reference) {
    UUID linked = references.get(reference);
    if (linked != null && !linked.equals(competition.id())) {
      throw new IllegalStateException(reference + " is linked to competition " + linked);
    }
    boolean otherReferenceInTheSameDataProvider =
        references.entrySet().stream()
            .anyMatch(entry ->
                entry.getValue().equals(competition.id())
                    && entry.getKey().dataProvider().equals(reference.dataProvider())
                    && !entry.getKey().equals(reference));
    if (otherReferenceInTheSameDataProvider) {
      throw new IllegalStateException(
          "competition " + competition.id() + " has another " + reference.dataProvider() + " id");
    }
    competitions.put(competition.id(), competition);
    references.put(reference, competition.id());
  }

  @Override
  public synchronized Optional<Competition> competition(UUID id) {
    return Optional.ofNullable(competitions.get(id));
  }

  @Override
  public synchronized Optional<Competition> competitionReferencedBy(ExternalReference reference) {
    return Optional.ofNullable(references.get(reference)).map(competitions::get);
  }

  @Override
  public synchronized Page<Competition> competitions(PageRequest request) {
    List<Competition> sorted = competitions.values().stream().sorted(BY_NAME_THEN_ID).toList();
    List<Competition> items =
        sorted.stream().skip(request.offset()).limit(request.limit()).toList();
    return new Page<>(items, request.offset(), request.limit(), sorted.size());
  }

  /** Forgets every competition and reference, as a new store. */
  public synchronized void clear() {
    competitions.clear();
    references.clear();
  }
}
