// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;

/** No {@link Player} has the id asked for. */
public final class PlayerNotFoundError extends DomainError {

  /** The {@link ProblemCode} of a player that does not exist. */
  public static final ProblemCode CODE = new ProblemCode("catalog.player-not-found");

  private static final long serialVersionUID = 1L;

  /** Creates the error of the missing player {@code id}. */
  public PlayerNotFoundError(UUID id) {
    super(CODE, "No player has the id " + id + ".");
  }
}
