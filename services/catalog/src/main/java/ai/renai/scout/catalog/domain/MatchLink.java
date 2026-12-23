// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The Match Link of one Ingestion Batch the catalog consumed, identified by the Ren Football {@code
 * id}: the {@code batch} as it was told, the {@link MatchLinkState}, the {@code reason} of a link
 * that is {@code UNLINKED} or {@code FAILED}, the {@code teams} of a link that is {@code LINKED} or
 * {@code CREATED}, the entities it {@code linked} and those it {@code created}, and the instant it
 * was {@code linkedAt}. The latest Match Link of a match is the one in force.
 */
public record MatchLink(
    UUID id,
    IngestionBatchIngested batch,
    MatchLinkState state,
    @Nullable String reason,
    @Nullable LinkedTeams teams,
    List<LinkedEntity> linked,
    List<LinkedEntity> created,
    Instant linkedAt) {

  /**
   * Accepts a {@code reason} only for a link that is {@code UNLINKED} or {@code FAILED}, and
   * requires a reason that is not blank there; copies {@code linked} and {@code created}, so the
   * record never changes.
   *
   * @throws IllegalArgumentException if {@code teams} is missing in the {@code LINKED} and {@code
   *     CREATED} states, or present outside them, or if {@code reason} is present, or blank,
   *     outside the {@code UNLINKED} and {@code FAILED} states, or missing in them
   */
  public MatchLink {
    boolean needsReason = state == MatchLinkState.UNLINKED || state == MatchLinkState.FAILED;
    if (needsReason != (reason != null) || (reason != null && reason.isBlank())) {
      throw new IllegalArgumentException(
          "match link " + id + " is " + state + " with the reason '" + reason + "'");
    }
    if (needsReason == (teams != null)) {
      throw new IllegalArgumentException(
          "match link " + id + " is " + state + " with the teams " + teams);
    }
    linked = List.copyOf(linked);
    created = List.copyOf(created);
  }

  /** Returns the reference of the match of the batch in its Data Provider. */
  public ExternalReference match() {
    return batch.match();
  }
}
