// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;

/** No {@link Competition} has the id asked for. */
public final class CompetitionNotFoundError extends DomainError {

  /** The {@link ProblemCode} of a competition that does not exist. */
  public static final ProblemCode CODE = new ProblemCode("catalog.competition-not-found");

  private static final long serialVersionUID = 1L;

  /** Creates the error of the missing competition {@code id}. */
  public CompetitionNotFoundError(UUID id) {
    super(CODE, "No competition has the id " + id + ".");
  }
}
