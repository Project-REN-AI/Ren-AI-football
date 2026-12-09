// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * How one Competition of a {@link CatalogSync} ended: {@code SYNCED}, with the {@code
 * competitionId} of the {@link Competition} it brought into the catalog when the sync knows it,
 * {@code FAILED} with the kebab-case code of the {@code failure}, or {@code CIRCUIT_OPEN}.
 */
public record CompetitionOutcome(
    String competition, Status status, @Nullable String failure, @Nullable UUID competitionId) {

  /**
   * Accepts a {@code failure} only for a competition that {@code FAILED}, and requires one there;
   * accepts a {@code competitionId} only for a competition that was {@code SYNCED}.
   *
   * @throws IllegalArgumentException if {@code failure} is present without the {@code FAILED}
   *     {@code status}, or missing with it, or {@code competitionId} is present without the {@code
   *     SYNCED} {@code status}
   */
  public CompetitionOutcome {
    if ((status == Status.FAILED) != (failure != null)) {
      throw new IllegalArgumentException(
          "competition " + competition + " is " + status + " with the failure " + failure);
    }
    if (competitionId != null && status != Status.SYNCED) {
      throw new IllegalArgumentException(
          "competition " + competition + " is " + status + " with the id " + competitionId);
    }
  }

  /** Returns the outcome of the competition {@code code} that the sync brought in as {@code id}. */
  public static CompetitionOutcome synced(String code, UUID id) {
    return new CompetitionOutcome(code, Status.SYNCED, null, id);
  }

  /** Returns the outcome of the competition {@code code} that failed with {@code failure}. */
  public static CompetitionOutcome failed(String code, String failure) {
    return new CompetitionOutcome(code, Status.FAILED, failure, null);
  }

  /**
   * Returns the outcome of the competition {@code code} that the open circuit of the Data Provider
   * kept out of the sync.
   */
  public static CompetitionOutcome circuitOpen(String code) {
    return new CompetitionOutcome(code, Status.CIRCUIT_OPEN, null, null);
  }

  /**
   * The outcome of one Competition: {@code SYNCED} when the catalog has what the Data Provider
   * sent, {@code FAILED} when the catalog kept what it had, {@code CIRCUIT_OPEN} when the catalog
   * kept what it had because the circuit of the Data Provider was open.
   */
  public enum Status {
    SYNCED,
    FAILED,
    CIRCUIT_OPEN
  }
}
