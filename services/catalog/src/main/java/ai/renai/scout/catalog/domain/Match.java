// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A game between two teams in the {@link Season} with the id {@code season}, identified by the Ren
 * Football {@code id}: the {@code homeTeam} and the {@code awayTeam}, by their {@link
 * ExternalReference}, the instant it {@code startsAt}, its {@link MatchStatus} and, once it is
 * {@code FINISHED}, its {@link MatchResult}.
 */
public record Match(
    UUID id,
    UUID season,
    ExternalReference homeTeam,
    ExternalReference awayTeam,
    Instant startsAt,
    MatchStatus status,
    @Nullable MatchResult result) {

  /**
   * Accepts a {@code result} only for a match that is {@code FINISHED}.
   *
   * @throws IllegalArgumentException if a match that is not {@code FINISHED} has a result
   */
  public Match {
    if (result != null && status != MatchStatus.FINISHED) {
      throw new IllegalArgumentException("match " + id + " is " + status + " but has a result");
    }
  }
}
