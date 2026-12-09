// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/** A Catalog Sync was asked for a Competition outside the configuration of the service. */
public final class UnknownCompetitionError extends DomainError {

  /** The {@link ProblemCode} of a competition the service does not sync. */
  public static final ProblemCode CODE = new ProblemCode("catalog.unknown-competition");

  private static final long serialVersionUID = 1L;

  /** Creates the error of the competition {@code code}, which the configuration lacks. */
  public UnknownCompetitionError(String code) {
    super(CODE, "The service does not sync the competition " + code + ".");
  }
}
