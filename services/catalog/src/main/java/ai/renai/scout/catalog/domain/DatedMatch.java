// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.LocalDate;
import java.util.Comparator;

/**
 * A Match of a Data Provider of Match Events, by its {@code reference} there, with the local {@code
 * date} it is played on. One dated match is more recent than another when it is played on a later
 * date or, on the same date, when its id is the greater number: the longer id, or of the same
 * length the one that sorts last character by character.
 */
public record DatedMatch(ExternalReference reference, LocalDate date)
    implements Comparable<DatedMatch> {

  private static final Comparator<DatedMatch> OLDEST_FIRST =
      Comparator.comparing(DatedMatch::date)
          .thenComparingInt((DatedMatch match) -> match.reference().id().length())
          .thenComparing(match -> match.reference().id());

  /** Orders the less recent match first. */
  @Override
  public int compareTo(DatedMatch other) {
    return OLDEST_FIRST.compare(this, other);
  }
}
