// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.RawRecordFailure;
import ai.renai.scout.catalog.domain.RawRecordSource;
import ai.renai.scout.catalog.domain.SourceEdition;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * In-memory {@link RawRecordSource} that serves the matches a test keeps, by their edition and
 * reference, and fails with {@code match-not-in-edition} for any other. The test can break it for
 * good or for the next few reads, as an ingestion that is down or answers outside the contract.
 */
public final class FakeRawRecordSource implements RawRecordSource {

  private final Map<Key, RawMatch> matches = new HashMap<>();
  private Optional<RawRecordFailure> failure = Optional.empty();
  private Optional<RawRecordFailure> transientFailure = Optional.empty();
  private int transientFailures;

  @Override
  public synchronized RawMatch match(IngestionBatchIngested batch) {
    if (failure.isPresent()) {
      throw failure.get();
    }
    if (transientFailures > 0 && transientFailure.isPresent()) {
      transientFailures--;
      throw transientFailure.get();
    }
    RawMatch match = matches.get(new Key(batch.edition(), batch.match()));
    if (match == null) {
      throw new RawRecordFailure(
          "match-not-in-edition", "the edition " + batch.edition() + " has no " + batch.match());
    }
    return match;
  }

  /** Serves {@code match} as the match with the reference {@code reference} of {@code edition}. */
  public synchronized void keep(
      SourceEdition edition, ExternalReference reference, RawMatch match) {
    matches.put(new Key(edition, reference), match);
  }

  /** Makes every later read fail with {@code failure}, until {@link #clear()}. */
  public synchronized void breakDown(RawRecordFailure failure) {
    this.failure = Optional.of(failure);
  }

  /** Makes the next {@code reads} reads fail with {@code failure}, and later ones read again. */
  public synchronized void failNext(int reads, RawRecordFailure failure) {
    this.transientFailure = Optional.of(failure);
    this.transientFailures = reads;
  }

  /** Forgets every match and every failure, as a new source. */
  public synchronized void clear() {
    matches.clear();
    failure = Optional.empty();
    transientFailure = Optional.empty();
    transientFailures = 0;
  }

  private record Key(SourceEdition edition, ExternalReference match) {}
}
