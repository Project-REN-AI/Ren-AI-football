// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import org.jspecify.annotations.Nullable;

/**
 * How one Competition of a {@link CatalogSync} ended: {@code SYNCED}, {@code FAILED} with the
 * kebab-case code of the {@code failure}, or {@code CIRCUIT_OPEN}.
 */
public record CompetitionOutcome(String competition, Status status, @Nullable String failure) {

  /**
   * Accepts a {@code failure} only for a competition that {@code FAILED}, and requires one there.
   *
   * @throws IllegalArgumentException if {@code failure} is present without the {@code FAILED}
   *     {@code status}, or missing with it
   */
  public CompetitionOutcome {
    if ((status == Status.FAILED) != (failure != null)) {
      throw new IllegalArgumentException(
          "competition " + competition + " is " + status + " with the failure " + failure);
    }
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
