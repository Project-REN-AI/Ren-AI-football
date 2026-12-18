// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.ingestion;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.RawRecordFailure;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import tools.jackson.databind.JsonNode;

final class StatsBombMatches {
  static final String DATA_PROVIDER = "statsbomb";

  private static final String MISSING_FIELD = "missing-field";
  private static final String MATCH_DATE = "match_date";

  private StatsBombMatches() {}

  static RawMatch translate(JsonNode matches, ExternalReference match) {
    if (!matches.isArray()) {
      throw new RawRecordFailure(MISSING_FIELD, "the matches file is not a list of matches");
    }
    JsonNode found = null;
    List<LocalDate> dates = new ArrayList<>();
    for (JsonNode candidate : matches) {
      dates.add(date(candidate, MATCH_DATE));
      if (match.id().equals(id(candidate, "match_id"))) {
        found = candidate;
      }
    }
    if (found == null) {
      throw new RawRecordFailure(
          "match-not-in-edition", "the matches file of the edition has no match " + match.id());
    }
    LocalDate date = date(found, MATCH_DATE);
    LocalTime kickOff = time(found, "kick_off");
    return new RawMatch(
        date,
        date.atTime(kickOff).toInstant(ZoneOffset.UTC),
        team(found.path("home_team"), "home"),
        team(found.path("away_team"), "away"),
        Collections.min(dates),
        Collections.max(dates),
        List.of(),
        List.of());
  }

  private static ProvidedTeam team(JsonNode team, String side) {
    return new ProvidedTeam(
        new ExternalReference(DATA_PROVIDER, id(team, side + "_team_id")),
        text(team, side + "_team_name"));
  }

  private static String id(JsonNode entity, String field) {
    JsonNode id = entity.path(field);
    if (!id.isIntegralNumber()) {
      throw missing(field);
    }
    return id.asString();
  }

  private static String text(JsonNode entity, String field) {
    JsonNode text = entity.path(field);
    if (!text.isString() || text.stringValue().isBlank()) {
      throw missing(field);
    }
    return text.stringValue();
  }

  private static LocalDate date(JsonNode entity, String field) {
    try {
      return LocalDate.parse(text(entity, field));
    } catch (DateTimeParseException e) {
      throw missing(field, e);
    }
  }

  private static LocalTime time(JsonNode entity, String field) {
    try {
      return LocalTime.parse(text(entity, field));
    } catch (DateTimeParseException e) {
      throw missing(field, e);
    }
  }

  private static RawRecordFailure missing(String field) {
    return new RawRecordFailure(MISSING_FIELD, lacks(field));
  }

  private static RawRecordFailure missing(String field, Throwable cause) {
    return new RawRecordFailure(MISSING_FIELD, lacks(field), cause);
  }

  private static String lacks(String field) {
    return "a match of the matches file lacks " + field + " or carries another type";
  }
}
