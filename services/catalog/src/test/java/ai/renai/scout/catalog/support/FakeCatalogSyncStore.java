// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.CatalogSync;
import ai.renai.scout.catalog.domain.CatalogSyncStore;
import ai.renai.scout.catalog.domain.CompetitionOutcome;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** In-memory {@link CatalogSyncStore}. */
public final class FakeCatalogSyncStore implements CatalogSyncStore {

  private static final Comparator<CatalogSync> BY_START_THEN_ID =
      Comparator.comparing(CatalogSync::startedAt).thenComparing(s -> s.id().toString());

  private final Map<UUID, CatalogSync> byId = new HashMap<>();

  @Override
  public synchronized void save(CatalogSync sync) {
    byId.put(sync.id(), sync);
  }

  @Override
  public synchronized Optional<CatalogSync> sync(UUID id) {
    return Optional.ofNullable(byId.get(id));
  }

  @Override
  public synchronized Optional<CatalogSync> latest() {
    return byId.values().stream().max(BY_START_THEN_ID);
  }

  @Override
  public synchronized Optional<Instant> lastSynced(UUID competition) {
    return byId.values().stream()
        .filter(sync ->
            sync.outcomes().stream()
                .anyMatch(outcome ->
                    outcome.status() == CompetitionOutcome.Status.SYNCED
                        && competition.equals(outcome.competitionId())))
        .map(CatalogSync::finishedAt)
        .filter(Objects::nonNull)
        .max(Comparator.naturalOrder());
  }

  @Override
  public synchronized Optional<UUID> syncedCompetition(String competition) {
    return byId.values().stream()
        .filter(sync -> syncedId(sync, competition).isPresent())
        .max(BY_START_THEN_ID)
        .flatMap(sync -> syncedId(sync, competition));
  }

  private static Optional<UUID> syncedId(CatalogSync sync, String competition) {
    return sync.outcomes().stream()
        .filter(outcome ->
            outcome.status() == CompetitionOutcome.Status.SYNCED
                && outcome.competition().equals(competition))
        .map(CompetitionOutcome::competitionId)
        .filter(Objects::nonNull)
        .findFirst();
  }

  /** Forgets every sync, as a new store. */
  public synchronized void clear() {
    byId.clear();
  }
}
