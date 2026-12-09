// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import ai.renai.scout.catalog.domain.DataProviderFailure;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import tools.jackson.databind.JsonNode;

final class FootballDataJson {

  private static final String INVALID_RESPONSE = "invalid-response";

  private FootballDataJson() {}

  static String id(JsonNode entity) {
    JsonNode id = entity.path("id");
    if (!id.isIntegralNumber()) {
      throw invalidResponse("an integer id", id);
    }
    return id.asString();
  }

  static String text(JsonNode entity, String field) {
    JsonNode value = entity.path(field);
    if (!value.isString() || value.stringValue().isBlank()) {
      throw invalidResponse("a text " + field, value);
    }
    return value.stringValue();
  }

  static int count(JsonNode entity, String field) {
    JsonNode value = entity.path(field);
    if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0) {
      throw invalidResponse("a count " + field, value);
    }
    return value.intValue();
  }

  static LocalDate date(JsonNode entity, String field) {
    String value = text(entity, field);
    try {
      return LocalDate.parse(value);
    } catch (DateTimeParseException e) {
      throw new DataProviderFailure(
          INVALID_RESPONSE, "football-data.org answered a " + field + " that is not a date", e);
    }
  }

  static Instant instant(JsonNode entity, String field) {
    String value = text(entity, field);
    try {
      return Instant.parse(value);
    } catch (DateTimeParseException e) {
      throw new DataProviderFailure(
          INVALID_RESPONSE, "football-data.org answered a " + field + " that is not an instant", e);
    }
  }

  static List<JsonNode> array(JsonNode entity, String field) {
    JsonNode value = entity.path(field);
    if (!value.isArray()) {
      throw invalidResponse("an array " + field, value);
    }
    return value.valueStream().toList();
  }

  static DataProviderFailure invalidResponse(String expected, JsonNode found) {
    return new DataProviderFailure(
        INVALID_RESPONSE,
        "football-data.org answered without " + expected + ", found " + found.getNodeType());
  }

  static DataProviderFailure invalidResponse(String detail) {
    return new DataProviderFailure(INVALID_RESPONSE, "football-data.org answered " + detail);
  }
}
