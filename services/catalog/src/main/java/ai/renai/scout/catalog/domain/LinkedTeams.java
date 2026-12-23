// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * The {@code home} and the {@code away} team of a match as its Data Provider tells them, each with
 * the team of the catalog a {@link MatchLink} landed it on. The reference is the one of the batch,
 * which the catalog may keep linked to another team.
 */
public record LinkedTeams(EntityReference home, EntityReference away) {

  /**
   * Returns how the Data Provider identifies each side of {@code match} as the match is now. A team
   * this link landed keeps its reference on whatever side it plays; any other team has its {@code
   * ownReference} or, when it has none, the reference of the side it took over.
   */
  public LinkedTeams sidesOf(
      Match match, Function<UUID, Optional<ExternalReference>> ownReference) {
    boolean swapped = match.homeTeam().equals(away.id()) || match.awayTeam().equals(home.id());
    return new LinkedTeams(
        side(match.homeTeam(), swapped ? away : home, ownReference),
        side(match.awayTeam(), swapped ? home : away, ownReference));
  }

  private static EntityReference side(
      UUID team, EntityReference landed, Function<UUID, Optional<ExternalReference>> ownReference) {
    return team.equals(landed.id())
        ? landed
        : new EntityReference(team, ownReference.apply(team).orElse(landed.reference()));
  }
}
