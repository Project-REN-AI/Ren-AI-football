// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

/**
 * Starts and runs each {@link CatalogSync}, one at a time in every replica: each sync holds the
 * {@link CatalogLock}, with its id as the token of the owner, from its start until its end.
 */
public final class CatalogSyncRunner {

  private static final String REJECTED_BY_CATALOG = "rejected-by-catalog";
  private static final String LOCK_LOST = "lock-lost";

  private final CompetitionCatalog catalog;
  private final DataProvider dataProvider;
  private final CatalogSyncStore syncs;
  private final CatalogLock lock;
  private final Clock clock;
  private final IdGenerator ids;
  private final List<String> competitions;
  private final DailySchedule schedule;
  private final Map<UUID, HeldCatalogLock> held = new ConcurrentHashMap<>();
  private Instant nextScheduled;

  /**
   * Creates the runner that syncs {@code competitions}, by their codes in the configuration, from
   * {@code dataProvider} into {@code catalog}, recording each sync in {@code syncs} and holding
   * {@code lock} while it runs, and runs the scheduled sync each day at the time of {@code
   * schedule}, from the next one after {@code clock} tells the current time.
   */
  public CatalogSyncRunner(
      CompetitionCatalog catalog,
      DataProvider dataProvider,
      CatalogSyncStore syncs,
      CatalogLock lock,
      Clock clock,
      IdGenerator ids,
      List<String> competitions,
      DailySchedule schedule) {
    this.catalog = catalog;
    this.dataProvider = dataProvider;
    this.syncs = syncs;
    this.lock = lock;
    this.clock = clock;
    this.ids = ids;
    this.competitions = List.copyOf(competitions);
    this.schedule = schedule;
    this.nextScheduled = schedule.nextAfter(clock.now());
  }

  /**
   * Takes the lock and records the start of a sync, by {@code trigger}, of {@code competition} or,
   * when it is empty, of every configured competition, and returns it without running it; the sync
   * holds the lock until it runs to its end.
   *
   * @throws UnknownCompetitionError if {@code competition} is not in the configuration
   * @throws DataProviderUnavailableError if the {@code trigger} is {@code MANUAL} and the circuit
   *     of the Data Provider is open; nothing is recorded then and the lock is not taken
   * @throws CatalogSyncInProgressError if another sync, in any replica, holds the lock; nothing is
   *     recorded then
   */
  public CatalogSync start(SyncTrigger trigger, Optional<String> competition) {
    List<String> covered = competition.map(this::configured).orElse(competitions);
    if (trigger == SyncTrigger.MANUAL && !dataProvider.acceptsCalls()) {
      throw new DataProviderUnavailableError(
          "The circuit of the Data Provider is open, so the sync would not reach it.");
    }
    UUID id = ids.next();
    HeldCatalogLock taken =
        HeldCatalogLock.take(lock, id, clock).orElseThrow(CatalogSyncInProgressError::new);
    boolean recorded = false;
    try {
      CatalogSync sync = new CatalogSync(id, trigger, clock.now(), null, covered, List.of());
      syncs.save(sync);
      held.put(id, taken);
      recorded = true;
      return sync;
    } finally {
      if (!recorded) {
        taken.release();
      }
    }
  }

  private List<String> configured(String competition) {
    if (!competitions.contains(competition)) {
      throw new UnknownCompetitionError(competition);
    }
    return List.of(competition);
  }

  /**
   * Starts and runs the scheduled sync of every configured competition when the clock has reached
   * the daily time since the last scheduled sync, or since this runner was created, and returns it;
   * returns empty, running nothing, otherwise. A daily time that passed while no runner was
   * checking runs once, on the next check. While another sync holds the lock, the scheduled sync
   * skips that day, records nothing and returns empty.
   */
  public Optional<CatalogSync> runScheduledIfDue() {
    Instant now = clock.now();
    Optional<CatalogSync> started;
    synchronized (this) {
      if (now.isBefore(nextScheduled)) {
        return Optional.empty();
      }
      try {
        started = Optional.of(start(SyncTrigger.SCHEDULED, Optional.empty()));
      } catch (CatalogSyncInProgressError _) {
        started = Optional.empty();
      }
      nextScheduled = schedule.nextAfter(now);
    }
    return started.map(this::run);
  }

  /**
   * Records the end of {@code started}, which this runner started but will never run, with no
   * outcome, and releases its lock, so that the next sync need not wait for the lock to expire.
   *
   * @throws IllegalArgumentException if this runner did not start {@code started}, or already ran
   *     it
   */
  public void abandon(CatalogSync started) {
    HeldCatalogLock owned = owned(started);
    try {
      syncs.save(withOutcomes(started, clock.now(), List.of()));
    } finally {
      held.remove(started.id());
      owned.release();
    }
  }

  private HeldCatalogLock owned(CatalogSync started) {
    HeldCatalogLock owned = held.get(started.id());
    if (owned == null) {
      throw new IllegalArgumentException("this runner holds no lock for the sync " + started.id());
    }
    return owned;
  }

  /**
   * Renews the lock of each sync still running once a third of its TTL has passed since the last
   * renewal, by the clock. A sync whose renewal the lock refuses or fails has lost the lock; the
   * failure of a renewal is then thrown.
   */
  public void renewLocksIfDue() {
    held.values().forEach(HeldCatalogLock::renewIfDue);
  }

  /**
   * Returns the sync with {@code id}.
   *
   * @throws CatalogSyncNotFoundError if no sync has {@code id}
   */
  public CatalogSync sync(UUID id) {
    return syncs.sync(id).orElseThrow(() -> CatalogSyncNotFoundError.withId(id));
  }

  /**
   * Returns the sync that started last.
   *
   * @throws CatalogSyncNotFoundError if no sync has started yet
   */
  public CatalogSync latest() {
    return syncs.latest().orElseThrow(CatalogSyncNotFoundError::noneYet);
  }

  /**
   * Syncs each competition of {@code started}, with its seasons and matches, one after another, and
   * records the outcome of each and the end of the sync. A competition the Data Provider fails to
   * describe is {@code FAILED} with the failure of the Data Provider, and one the catalog rejects,
   * such as one with a blank name, is {@code FAILED} with {@code rejected-by-catalog}; neither
   * stops the others, and the catalog keeps nothing of a competition that failed. What the Data
   * Provider no longer sends stays in the catalog. Once the circuit of the Data Provider is open,
   * that competition and every one after it are {@code CIRCUIT_OPEN}, and the Data Provider is not
   * asked for them. Once the sync has lost the lock, it calls the Data Provider no more, and each
   * competition not yet done is {@code FAILED} with {@code lock-lost}. The outcome of each
   * competition is recorded as soon as it is done, and the end is recorded even when the sync stops
   * early on an unexpected failure, which is then thrown. Once the end is recorded, the catalog
   * tells that when each competition {@code SYNCED} was last updated changed. The lock is released
   * after that.
   *
   * @throws IllegalArgumentException if this runner did not start {@code started}, or already ran
   *     it
   */
  public CatalogSync run(CatalogSync started) {
    HeldCatalogLock owned = owned(started);
    List<CompetitionOutcome> outcomes = new ArrayList<>();
    CatalogSync current = started;
    boolean stopped = false;
    try {
      for (String code : started.competitions()) {
        CompetitionOutcome outcome;
        if (owned.lost()) {
          outcome = lockLost(code);
        } else if (stopped) {
          outcome = CompetitionOutcome.circuitOpen(code);
        } else {
          outcome = syncCompetition(code);
        }
        stopped = outcome.status() == CompetitionOutcome.Status.CIRCUIT_OPEN;
        outcomes.add(outcome);
        current = withOutcomes(started, null, outcomes);
        syncs.save(current);
      }
    } finally {
      try {
        current = withOutcomes(started, clock.now(), outcomes);
        syncs.save(current);
        tellUpdatedAtChanged(outcomes);
      } finally {
        held.remove(started.id());
        owned.release();
      }
    }
    return current;
  }

  private void tellUpdatedAtChanged(List<CompetitionOutcome> outcomes) {
    for (CompetitionOutcome outcome : outcomes) {
      UUID synced = outcome.competitionId();
      if (synced != null) {
        catalog.updatedAtChanged(synced);
      }
    }
  }

  private static CompetitionOutcome lockLost(String code) {
    return CompetitionOutcome.failed(code, LOCK_LOST);
  }

  private static CatalogSync withOutcomes(
      CatalogSync started, @Nullable Instant finishedAt, List<CompetitionOutcome> outcomes) {
    return new CatalogSync(
        started.id(),
        started.trigger(),
        started.startedAt(),
        finishedAt,
        started.competitions(),
        outcomes);
  }

  private CompetitionOutcome syncCompetition(String code) {
    try {
      Competition recorded = catalog.record(dataProvider.competition(code));
      return CompetitionOutcome.synced(code, recorded.id());
    } catch (DataProviderUnavailableError _) {
      return CompetitionOutcome.circuitOpen(code);
    } catch (DataProviderFailure failure) {
      return CompetitionOutcome.failed(code, failure.failure());
    } catch (IllegalArgumentException | IllegalStateException _) {
      return CompetitionOutcome.failed(code, REJECTED_BY_CATALOG);
    }
  }
}
