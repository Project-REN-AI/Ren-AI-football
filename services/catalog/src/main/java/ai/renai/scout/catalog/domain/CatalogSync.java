// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One run that brings the configured Competitions of a Data Provider into the catalog: what started
 * it, when it started and finished, the {@code competitions} it covers, by their codes in the
 * configuration, and the {@code outcomes} of those already done, in the same order. It only creates
 * and updates; what the Data Provider stops sending stays in the catalog.
 */
public record CatalogSync(
    UUID id,
    SyncTrigger trigger,
    Instant startedAt,
    @Nullable Instant finishedAt,
    List<String> competitions,
    List<CompetitionOutcome> outcomes) {

  /**
   * Accepts only {@code outcomes} that follow {@code competitions} in step: the outcome at each
   * position is the one of the competition at that position. Copies both, so the record never
   * changes.
   *
   * @throws IllegalArgumentException if {@code outcomes} are out of step with {@code competitions}
   */
  public CatalogSync {
    competitions = List.copyOf(competitions);
    outcomes = List.copyOf(outcomes);
    boolean inStep = outcomes.size() <= competitions.size();
    for (int position = 0; inStep && position < outcomes.size(); position++) {
      inStep = outcomes.get(position).competition().equals(competitions.get(position));
    }
    if (!inStep) {
      throw new IllegalArgumentException(
          "outcomes " + outcomes + " are out of step with the competitions " + competitions);
    }
  }
}
