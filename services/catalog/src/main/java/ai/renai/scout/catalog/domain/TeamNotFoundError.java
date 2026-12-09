// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;

/** No {@link Team} has the id asked for. */
public final class TeamNotFoundError extends DomainError {

  /** The {@link ProblemCode} of a team that does not exist. */
  public static final ProblemCode CODE = new ProblemCode("catalog.team-not-found");

  private static final long serialVersionUID = 1L;

  /** Creates the error of the missing team {@code id}. */
  public TeamNotFoundError(UUID id) {
    super(CODE, "No team has the id " + id + ".");
  }
}
