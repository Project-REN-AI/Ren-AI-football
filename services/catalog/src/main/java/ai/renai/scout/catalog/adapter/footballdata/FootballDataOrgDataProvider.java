// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import ai.renai.scout.catalog.domain.DataProvider;
import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import tools.jackson.databind.JsonNode;

/**
 * {@link DataProvider} over the v4 API of football-data.org, the anti-corruption layer that
 * translates what it answers into the vocabulary of the catalog. A field the catalog needs that the
 * answer lacks, or carries with another type, is an {@code invalid-response} failure of that
 * competition, never a value made up in its place.
 */
public final class FootballDataOrgDataProvider implements DataProvider {

  /** The Data Provider of each {@link ExternalReference} this adapter translates. */
  public static final String DATA_PROVIDER = "football-data";

  private final FootballDataClient client;

  /** Reads football-data.org as {@code properties} configure it. */
  public FootballDataOrgDataProvider(FootballDataProperties properties) {
    this.client = new FootballDataClient(properties);
  }

  @Override
  public ProvidedCompetition competition(String code) {
    JsonNode competition = client.get("competitions/" + code, "unknown-competition");
    return new ProvidedCompetition(
        new ExternalReference(DATA_PROVIDER, id(competition)),
        text(competition, "name"),
        text(competition.path("area"), "name"));
  }

  private static String id(JsonNode entity) {
    JsonNode id = entity.path("id");
    if (!id.isIntegralNumber()) {
      throw invalidResponse("an integer id", id);
    }
    return id.asString();
  }

  private static String text(JsonNode entity, String field) {
    JsonNode value = entity.path(field);
    if (!value.isString() || value.stringValue().isBlank()) {
      throw invalidResponse("a text " + field, value);
    }
    return value.stringValue();
  }

  private static DataProviderFailure invalidResponse(String expected, JsonNode found) {
    return new DataProviderFailure(
        "invalid-response",
        "football-data.org answered without " + expected + ", found " + found.getNodeType());
  }
}
