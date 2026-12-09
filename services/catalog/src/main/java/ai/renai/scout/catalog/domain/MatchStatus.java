// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/**
 * Where a {@link Match} stands in the calendar, in the closed vocabulary of Ren Football into which
 * the vocabulary of each Data Provider is translated.
 */
public enum MatchStatus {
  SCHEDULED,
  IN_PLAY,
  FINISHED,
  POSTPONED,
  CANCELLED
}
