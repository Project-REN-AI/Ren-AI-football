// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import ai.renai.scout.catalog.domain.CatalogChanged.Entity;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Purges from the catalog what came from one Data Provider, holding the {@link CatalogLock}, as a
 * {@link CatalogSync} does, so that neither runs while the other does. See ADR-0021 and ADR-0023.
 */
public final class DataProviderPurge {

  private static final List<Entity> DEPENDENTS_FIRST =
      List.of(Entity.MATCH, Entity.PLAYER, Entity.TEAM, Entity.SEASON, Entity.COMPETITION);
  private static final int ENTITIES_PER_READ = 200;

  private final CatalogStore store;
  private final CatalogLock lock;
  private final Clock clock;
  private final IdGenerator ids;
  private final CatalogChangedHandler changeHandler;
  private final Set<String> dataProviders;

  /**
   * Creates the purge of each of {@code dataProviders} from {@code store}, which takes {@code lock}
   * with an owner from {@code ids}, renews it by {@code clock}, and hands each {@link
   * CatalogChanged} to {@code changeHandler}.
   */
  public DataProviderPurge(
      CatalogStore store,
      CatalogLock lock,
      Clock clock,
      IdGenerator ids,
      CatalogChangedHandler changeHandler,
      Set<String> dataProviders) {
    this.store = store;
    this.lock = lock;
    this.clock = clock;
    this.ids = ids;
    this.changeHandler = changeHandler;
    this.dataProviders = Set.copyOf(dataProviders);
  }

  /**
   * Deletes each entity only {@code dataProvider} has a reference of, and removes the reference of
   * {@code dataProvider} from each entity another Data Provider has a reference of too, and returns
   * how many of each it deleted and unlinked. An entity that only {@code dataProvider} knows, but
   * that an entity it keeps needs, such as the season or a team of a match another Data Provider
   * knows, or the competition of a season it keeps, is unlinked and kept, so that nothing kept
   * refers to what is gone. Either the whole purge is committed or nothing is; once it is, each
   * entity deleted or unlinked is told as {@link CatalogChanged}. The lock is released after that.
   *
   * @throws UnknownDataProviderError if the service does not know {@code dataProvider}
   * @throws CatalogSyncInProgressError if a sync or another purge, in any replica, holds the lock;
   *     nothing is purged then
   * @throws IllegalStateException if the purge lost the lock before its commit; nothing is purged
   *     then
   */
  public PurgeOutcome purge(String dataProvider) {
    if (!dataProviders.contains(dataProvider)) {
      throw new UnknownDataProviderError(dataProvider);
    }
    HeldCatalogLock held =
        HeldCatalogLock.take(lock, ids.next(), clock)
            .orElseThrow(() ->
                new CatalogSyncInProgressError(
                    "A Catalog Sync or another purge is running; this purge did not start."));
    try {
      List<CatalogChanged> changed = new ArrayList<>();
      PurgeOutcome outcome =
          store.atomically(() -> {
            changed.clear();
            return purgeHolding(held, dataProvider, changed);
          });
      changeHandler.handle(changed);
      return outcome;
    } finally {
      held.release();
    }
  }

  private PurgeOutcome purgeHolding(
      HeldCatalogLock held, String dataProvider, List<CatalogChanged> changed) {
    List<ReferencedEntity> referenced = store.referencedIn(dataProvider);
    Map<Entity, Integer> deleted = new EnumMap<>(Entity.class);
    Map<Entity, Integer> unlinked = new EnumMap<>(Entity.class);
    for (Entity kind : DEPENDENTS_FIRST) {
      for (ReferencedEntity entity : referenced) {
        if (entity.entity() != kind) {
          continue;
        }
        held.renewIfDue();
        changed.addAll(changesOf(kind, entity.id()));
        if (!entity.knownByAnotherDataProvider() && store.delete(kind, entity.id())) {
          deleted.merge(kind, 1, Integer::sum);
        } else {
          store.unlink(kind, entity.id(), dataProvider);
          unlinked.merge(kind, 1, Integer::sum);
        }
      }
    }
    if (held.lost()) {
      throw new IllegalStateException(
          "the purge of " + dataProvider + " lost the lock of the catalog before its commit");
    }
    return new PurgeOutcome(dataProvider, deleted, unlinked);
  }

  private List<CatalogChanged> changesOf(Entity kind, UUID id) {
    return switch (kind) {
      case COMPETITION -> List.of(CatalogChanged.competition(id));
      case SEASON -> seasonChanges(id);
      case MATCH -> matchChanges(id);
      case TEAM -> teamChanges(id);
      case PLAYER -> playerChanges(id);
    };
  }

  private List<CatalogChanged> seasonChanges(UUID id) {
    List<CatalogChanged> changes = new ArrayList<>();
    store
        .season(id)
        .ifPresent(season -> {
          changes.add(CatalogChanged.season(id, season.competition()));
          Page<Team> page;
          int offset = 0;
          do {
            page = store.teams(id, new PageRequest(offset, ENTITIES_PER_READ));
            page.items()
                .forEach(team -> {
                  changes.add(CatalogChanged.team(team.id(), id, season.competition()));
                  changes.addAll(squadPlayerChanges(team.id(), id));
                });
            offset += ENTITIES_PER_READ;
          } while (offset < page.total());
        });
    return changes;
  }

  private List<CatalogChanged> matchChanges(UUID id) {
    return store
        .match(id)
        .flatMap(match -> store.season(match.season()))
        .map(season -> List.of(CatalogChanged.match(id, season.id(), season.competition())))
        .orElseGet(List::of);
  }

  private List<CatalogChanged> teamChanges(UUID id) {
    List<CatalogChanged> changes = new ArrayList<>();
    changes.add(CatalogChanged.team(id));
    for (Season season : store.seasonsOf(id)) {
      changes.add(CatalogChanged.team(id, season.id(), season.competition()));
      changes.addAll(squadPlayerChanges(id, season.id()));
    }
    return changes;
  }

  private List<CatalogChanged> squadPlayerChanges(UUID team, UUID season) {
    List<CatalogChanged> changes = new ArrayList<>();
    Page<SquadMembership> page;
    int offset = 0;
    do {
      page = store.squad(team, season, new PageRequest(offset, ENTITIES_PER_READ));
      page.items()
          .forEach(membership -> changes.add(CatalogChanged.player(membership.player().id())));
      offset += ENTITIES_PER_READ;
    } while (offset < page.total());
    return changes;
  }

  private List<CatalogChanged> playerChanges(UUID id) {
    List<CatalogChanged> changes = new ArrayList<>();
    changes.add(CatalogChanged.player(id));
    for (SquadMembership membership : store.squadMembershipsOf(id)) {
      store
          .season(membership.season())
          .ifPresent(season ->
              changes.add(
                  CatalogChanged.team(membership.team(), season.id(), season.competition())));
    }
    return changes;
  }
}
