// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;

/** No {@link MatchLink} is in force for the match asked for. */
public final class MatchLinkNotFoundError extends DomainError {

  /** The {@link ProblemCode} of a match without a Match Link. */
  public static final ProblemCode CODE = new ProblemCode("catalog.match-link-not-found");

  private static final long serialVersionUID = 1L;

  /** Creates the error of the match with the reference {@code match}, which has no link. */
  public MatchLinkNotFoundError(ExternalReference match) {
    super(CODE, "The match " + match.id() + " of " + match.dataProvider() + " has no match link.");
  }

  /** Creates the error of the match with {@code id}, which {@code dataProvider} links to none. */
  public MatchLinkNotFoundError(UUID id, String dataProvider) {
    super(
        CODE,
        "The match " + id + " has no match link in force with a match of " + dataProvider + ".");
  }
}
