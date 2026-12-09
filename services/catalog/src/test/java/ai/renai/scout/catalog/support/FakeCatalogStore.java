// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.Match;
import ai.renai.scout.catalog.domain.Page;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.domain.Season;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** In-memory {@link CatalogStore}. */
public final class FakeCatalogStore implements CatalogStore {

  private static final Comparator<Competition> BY_NAME_THEN_ID =
      Comparator.comparing(Competition::name).thenComparing(c -> c.id().toString());
  private static final Comparator<Season> LATEST_START_FIRST_THEN_ID =
      Comparator.comparing(Season::startDate).reversed().thenComparing(s -> s.id().toString());
  private static final Comparator<Match> BY_START_THEN_ID =
      Comparator.comparing(Match::startsAt).thenComparing(m -> m.id().toString());

  private Entities<Competition> competitionTable = new Entities<>();
  private Entities<Season> seasonTable = new Entities<>();
  private Entities<Match> matchTable = new Entities<>();

  @Override
  public synchronized <T> T atomically(Supplier<T> changes) {
    Entities<Competition> competitionsBefore = competitionTable.copy();
    Entities<Season> seasonsBefore = seasonTable.copy();
    Entities<Match> matchesBefore = matchTable.copy();
    boolean kept = false;
    try {
      T result = changes.get();
      kept = true;
      return result;
    } finally {
      if (!kept) {
        competitionTable = competitionsBefore;
        seasonTable = seasonsBefore;
        matchTable = matchesBefore;
      }
    }
  }

  @Override
  public synchronized void saveCompetition(Competition competition, ExternalReference reference) {
    competitionTable.save(competition.id(), competition, reference);
  }

  @Override
  public synchronized Optional<Competition> competition(UUID id) {
    return competitionTable.byId(id);
  }

  @Override
  public synchronized Optional<Competition> competitionReferencedBy(ExternalReference reference) {
    return competitionTable.referencedBy(reference);
  }

  @Override
  public synchronized Page<Competition> competitions(PageRequest request) {
    return competitionTable.page(c -> true, BY_NAME_THEN_ID, request);
  }

  @Override
  public synchronized void saveSeason(Season season, ExternalReference reference) {
    seasonTable.save(season.id(), season, reference);
  }

  @Override
  public synchronized Optional<Season> season(UUID id) {
    return seasonTable.byId(id);
  }

  @Override
  public synchronized Optional<Season> seasonReferencedBy(ExternalReference reference) {
    return seasonTable.referencedBy(reference);
  }

  @Override
  public synchronized Page<Season> seasons(UUID competition, PageRequest request) {
    return seasonTable.page(
        s -> s.competition().equals(competition), LATEST_START_FIRST_THEN_ID, request);
  }

  @Override
  public synchronized void saveMatch(Match match, ExternalReference reference) {
    matchTable.save(match.id(), match, reference);
  }

  @Override
  public synchronized Optional<Match> match(UUID id) {
    return matchTable.byId(id);
  }

  @Override
  public synchronized Optional<Match> matchReferencedBy(ExternalReference reference) {
    return matchTable.referencedBy(reference);
  }

  @Override
  public synchronized Page<Match> matches(UUID season, PageRequest request) {
    return matchTable.page(m -> m.season().equals(season), BY_START_THEN_ID, request);
  }

  /** Forgets every competition, season, match and reference, as a new store. */
  public synchronized void clear() {
    competitionTable = new Entities<>();
    seasonTable = new Entities<>();
    matchTable = new Entities<>();
  }

  private static final class Entities<E> {

    private final Map<UUID, E> entities = new HashMap<>();
    private final Map<ExternalReference, UUID> references = new HashMap<>();

    Entities<E> copy() {
      Entities<E> copy = new Entities<>();
      copy.entities.putAll(entities);
      copy.references.putAll(references);
      return copy;
    }

    void save(UUID id, E entity, ExternalReference reference) {
      UUID linked = references.get(reference);
      if (linked != null && !linked.equals(id)) {
        throw new IllegalStateException(reference + " is linked to " + linked);
      }
      boolean otherReferenceInTheSameDataProvider =
          references.entrySet().stream()
              .anyMatch(entry ->
                  entry.getValue().equals(id)
                      && entry.getKey().dataProvider().equals(reference.dataProvider())
                      && !entry.getKey().equals(reference));
      if (otherReferenceInTheSameDataProvider) {
        throw new IllegalStateException(id + " has another " + reference.dataProvider() + " id");
      }
      entities.put(id, entity);
      references.put(reference, id);
    }

    Optional<E> byId(UUID id) {
      return Optional.ofNullable(entities.get(id));
    }

    Optional<E> referencedBy(ExternalReference reference) {
      return Optional.ofNullable(references.get(reference)).map(entities::get);
    }

    Page<E> page(Predicate<E> listed, Comparator<E> order, PageRequest request) {
      List<E> sorted = entities.values().stream().filter(listed).sorted(order).toList();
      List<E> items = sorted.stream().skip(request.offset()).limit(request.limit()).toList();
      return new Page<>(items, request, sorted.size());
    }
  }
}
