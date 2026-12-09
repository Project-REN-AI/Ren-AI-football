// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Starts and runs each {@link CatalogSync}. */
public final class CatalogSyncRunner {

  private static final String REJECTED_BY_CATALOG = "rejected-by-catalog";

  private final CompetitionCatalog catalog;
  private final DataProvider dataProvider;
  private final CatalogSyncStore syncs;
  private final Clock clock;
  private final IdGenerator ids;
  private final List<String> competitions;
  private final DailySchedule schedule;
  private Instant nextScheduled;

  /**
   * Creates the runner that syncs {@code competitions}, by their codes in the configuration, from
   * {@code dataProvider} into {@code catalog}, recording each sync in {@code syncs}, and runs the
   * scheduled sync each day at the time of {@code schedule}, from the next one after {@code clock}
   * tells the current time.
   */
  public CatalogSyncRunner(
      CompetitionCatalog catalog,
      DataProvider dataProvider,
      CatalogSyncStore syncs,
      Clock clock,
      IdGenerator ids,
      List<String> competitions,
      DailySchedule schedule) {
    this.catalog = catalog;
    this.dataProvider = dataProvider;
    this.syncs = syncs;
    this.clock = clock;
    this.ids = ids;
    this.competitions = List.copyOf(competitions);
    this.schedule = schedule;
    this.nextScheduled = schedule.nextAfter(clock.now());
  }

  /**
   * Records the start of a sync, by {@code trigger}, of {@code competition} or, when it is empty,
   * of every configured competition, and returns it without running it.
   *
   * @throws UnknownCompetitionError if {@code competition} is not in the configuration
   * @throws DataProviderUnavailableError if the {@code trigger} is {@code MANUAL} and the circuit
   *     of the Data Provider is open
   */
  public CatalogSync start(SyncTrigger trigger, Optional<String> competition) {
    List<String> covered = competition.map(this::configured).orElse(competitions);
    if (trigger == SyncTrigger.MANUAL && !dataProvider.acceptsCalls()) {
      throw new DataProviderUnavailableError(
          "The circuit of the Data Provider is open, so the sync would not reach it.");
    }
    CatalogSync sync = new CatalogSync(ids.next(), trigger, clock.now(), null, covered, List.of());
    syncs.save(sync);
    return sync;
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
   * checking runs once, on the next check.
   */
  public Optional<CatalogSync> runScheduledIfDue() {
    Instant now = clock.now();
    CatalogSync started;
    synchronized (this) {
      if (now.isBefore(nextScheduled)) {
        return Optional.empty();
      }
      started = start(SyncTrigger.SCHEDULED, Optional.empty());
      nextScheduled = schedule.nextAfter(now);
    }
    return Optional.of(run(started));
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
   * Syncs each competition of {@code started}, one after another, and records the outcome of each
   * and the end of the sync. A competition the Data Provider fails to describe is {@code FAILED}
   * with the failure of the Data Provider, and one the catalog rejects, such as one with a blank
   * name, is {@code FAILED} with {@code rejected-by-catalog}; neither stops the others. What the
   * Data Provider no longer sends stays in the catalog. Once the circuit of the Data Provider is
   * open, that competition and every one after it are {@code CIRCUIT_OPEN}, and the Data Provider
   * is not asked for them. The outcome of each competition is recorded as soon as it is done, and
   * the end is recorded even when the sync stops early on an unexpected failure, which is then
   * thrown.
   */
  public CatalogSync run(CatalogSync started) {
    List<CompetitionOutcome> outcomes = new ArrayList<>();
    CatalogSync current = started;
    boolean stopped = false;
    try {
      for (String code : started.competitions()) {
        CompetitionOutcome outcome = stopped ? circuitOpen(code) : syncCompetition(code);
        stopped = outcome.status() == CompetitionOutcome.Status.CIRCUIT_OPEN;
        outcomes.add(outcome);
        current = withOutcomes(started, null, outcomes);
        syncs.save(current);
      }
    } finally {
      current = withOutcomes(started, clock.now(), outcomes);
      syncs.save(current);
    }
    return current;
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
      ProvidedCompetition provided = dataProvider.competition(code);
      catalog.record(provided.reference(), provided.name(), provided.area());
      return new CompetitionOutcome(code, CompetitionOutcome.Status.SYNCED, null);
    } catch (DataProviderUnavailableError _) {
      return circuitOpen(code);
    } catch (DataProviderFailure failure) {
      return new CompetitionOutcome(code, CompetitionOutcome.Status.FAILED, failure.failure());
    } catch (IllegalArgumentException | IllegalStateException _) {
      return new CompetitionOutcome(code, CompetitionOutcome.Status.FAILED, REJECTED_BY_CATALOG);
    }
  }

  private static CompetitionOutcome circuitOpen(String code) {
    return new CompetitionOutcome(code, CompetitionOutcome.Status.CIRCUIT_OPEN, null);
  }
}
