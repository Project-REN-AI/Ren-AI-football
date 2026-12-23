// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.List;

/**
 * How one Data Provider identifies a {@code match} of the catalog, its {@code homeTeam}, its {@code
 * awayTeam} and the {@code players} of its lineups, according to the {@link MatchLink} in force.
 */
public record MatchReferences(
    EntityReference match,
    EntityReference homeTeam,
    EntityReference awayTeam,
    List<EntityReference> players) {

  /** Copies {@code players}, so the record never changes. */
  public MatchReferences {
    players = List.copyOf(players);
  }
}
