// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;

/** No {@link Season} has the id asked for. */
public final class SeasonNotFoundError extends DomainError {

  /** The {@link ProblemCode} of a season that does not exist. */
  public static final ProblemCode CODE = new ProblemCode("catalog.season-not-found");

  private static final long serialVersionUID = 1L;

  /** Creates the error of the missing season {@code id}. */
  public SeasonNotFoundError(UUID id) {
    super(CODE, "No season has the id " + id + ".");
  }
}
