// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;

/** The time of day, in UTC, of the scheduled {@link CatalogSync}, off the turn of the hour. */
public record DailySchedule(LocalTime at) {

  /**
   * Accepts only a time {@code at} outside the first minute of an hour.
   *
   * @throws IllegalArgumentException if {@code at} is in the first minute of an hour
   */
  public DailySchedule {
    if (at.getMinute() == 0) {
      throw new IllegalArgumentException(
          "the daily sync must run off the turn of the hour, got " + at);
    }
  }

  /** Returns the first instant at the daily time that comes after {@code instant}. */
  public Instant nextAfter(Instant instant) {
    Instant sameDay = instant.atOffset(ZoneOffset.UTC).with(at).toInstant();
    return sameDay.isAfter(instant) ? sameDay : sameDay.plus(Duration.ofDays(1));
  }
}
