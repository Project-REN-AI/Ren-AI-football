// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/**
 * The Data Provider refuses calls for now, without being asked: its circuit is open after too many
 * of its calls failed. See ADR-0024.
 */
public final class DataProviderUnavailableError extends DomainError {

  /** The {@link ProblemCode} of a dependency that is down or behind an open circuit. */
  public static final ProblemCode CODE = new ProblemCode("common.dependency-unavailable");

  private static final long serialVersionUID = 1L;

  /** Creates the error of the Data Provider, explained by {@code detail}. */
  public DataProviderUnavailableError(String detail) {
    super(CODE, detail);
  }
}
