// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import ai.renai.scout.catalog.domain.DataProvider;
import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.domain.TokenBucket;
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

  /**
   * Reads football-data.org as {@code properties} configure it, each call only with a token of
   * {@code bucket}, waiting for one up to the maximum wait of {@code quota}. A {@code 429} drains
   * {@code bucket} until the {@code Retry-After} of the answer, or for a minute when it has no
   * delay in seconds. See ADR-0022. A call that times out or that football-data.org answers with
   * {@code 5xx} or {@code 429} is retried as {@code resilience} configures, each attempt with a
   * token of its own and a {@code 429} only once the bucket gives the next one; once too many calls
   * fail, the circuit of football-data.org opens and refuses calls without reading it. See
   * ADR-0024.
   */
  public FootballDataOrgDataProvider(
      FootballDataProperties properties,
      TokenBucket bucket,
      FootballDataQuotaProperties quota,
      FootballDataResilienceProperties resilience) {
    this(properties, bucket, quota, resilience, Thread::sleep);
  }

  FootballDataOrgDataProvider(
      FootballDataProperties properties,
      TokenBucket bucket,
      FootballDataQuotaProperties quota,
      FootballDataResilienceProperties resilience,
      Pause pause) {
    this.client = new FootballDataClient(properties, bucket, quota.maxWait(), pause, resilience);
  }

  @Override
  public ProvidedCompetition competition(String code) {
    JsonNode competition = client.get("competitions/" + code, "unknown-competition");
    return new ProvidedCompetition(
        new ExternalReference(DATA_PROVIDER, id(competition)),
        text(competition, "name"),
        text(competition.path("area"), "name"));
  }

  @Override
  public boolean acceptsCalls() {
    return client.acceptsCalls();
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
