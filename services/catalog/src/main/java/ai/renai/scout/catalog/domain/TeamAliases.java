// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.Map;
import java.util.Optional;

/**
 * The aliases of {@link Team Teams} that the configuration gives the Match Link: each {@link
 * NormalizedTeamName} a Data Provider gives a team, mapped to the name of that team in the catalog
 * as the configuration writes it.
 */
public record TeamAliases(Map<NormalizedTeamName, String> targets) {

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
   * Returns the name, as the configuration writes it, of the team of the catalog that {@code
   * provided} is an alias of, or empty when it is not an alias.
   */
  public Optional<String> targetOf(NormalizedTeamName provided) {
    return Optional.ofNullable(targets.get(provided));
  }
}
