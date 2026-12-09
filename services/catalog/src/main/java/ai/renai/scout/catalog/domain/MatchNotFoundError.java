// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;

/** No {@link Match} has the id asked for. */
public final class MatchNotFoundError extends DomainError {

  /** The {@link ProblemCode} of a match that does not exist. */
  public static final ProblemCode CODE = new ProblemCode("catalog.match-not-found");

  private static final long serialVersionUID = 1L;

  /** Creates the error of the missing match {@code id}. */
  public MatchNotFoundError(UUID id) {
    super(CODE, "No match has the id " + id + ".");
  }
}
