// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.Map;
import java.util.Optional;

/**
 * The aliases of {@link Team Teams} that the configuration gives the Match Link: each {@link
 * NormalizedTeamName} a Data Provider gives a team, mapped to the {@link NormalizedTeamName} of the
 * current name of that team in the catalog.
 */
public record TeamAliases(Map<NormalizedTeamName, NormalizedTeamName> targets) {

  private static final TeamAliases NONE = new TeamAliases(Map.of());

  /** Keeps an unmodifiable copy of {@code targets}. */
  public TeamAliases {
    targets = Map.copyOf(targets);
  }

  /** Returns the aliases that map no name. */
  public static TeamAliases none() {
    return NONE;
  }

  /**
   * Returns the name of the team of the catalog that {@code provided} is an alias of, or empty when
   * it is not an alias.
   */
  public Optional<NormalizedTeamName> targetOf(NormalizedTeamName provided) {
    return Optional.ofNullable(targets.get(provided));
  }
}
