// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import static ai.renai.scout.catalog.adapter.footballdata.FootballDataJson.array;
import static ai.renai.scout.catalog.adapter.footballdata.FootballDataJson.date;
import static ai.renai.scout.catalog.adapter.footballdata.FootballDataJson.id;
import static ai.renai.scout.catalog.adapter.footballdata.FootballDataJson.text;

import ai.renai.scout.catalog.domain.DataProvider;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.domain.ProvidedSeason;
import ai.renai.scout.catalog.domain.TokenBucket;
import tools.jackson.databind.JsonNode;

/**
 * {@link DataProvider} over the v4 API of football-data.org, the anti-corruption layer that
 * translates what it answers into the vocabulary of the catalog: the competition, with the seasons
 * it lists, from {@code GET /competitions/{code}}, and the matches of its current season from
 * {@code GET /competitions/{code}/matches}. The status of each match becomes a {@code MatchStatus},
 * and the score of a finished match its {@code MatchResult}. A field the catalog needs that the
 * answer lacks, or carries with another type, and a match status or a score duration the catalog
 * does not know, is an {@code invalid-response} failure of that competition, never a value made up
 * in its place.
 */
public final class FootballDataOrgDataProvider implements DataProvider {

  /** The Data Provider of each {@link ExternalReference} this adapter translates. */
  public static final String DATA_PROVIDER = "football-data";

  private static final String UNKNOWN_COMPETITION = "unknown-competition";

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
    String path = "competitions/" + code;
    JsonNode competition = client.get(path, UNKNOWN_COMPETITION);
    ExternalReference reference = new ExternalReference(DATA_PROVIDER, id(competition));
    String name = text(competition, "name");
    String area = text(competition.path("area"), "name");
    var seasons =
        array(competition, "seasons").stream().map(FootballDataOrgDataProvider::season).toList();
    var matches =
        array(client.get(path + "/matches", UNKNOWN_COMPETITION), "matches").stream()
            .map(FootballDataMatches::translate)
            .toList();
    return new ProvidedCompetition(reference, name, area, seasons, matches);
  }

  @Override
  public boolean acceptsCalls() {
    return client.acceptsCalls();
  }

  private static ProvidedSeason season(JsonNode season) {
    return new ProvidedSeason(
        new ExternalReference(DATA_PROVIDER, id(season)),
        date(season, "startDate"),
        date(season, "endDate"));
  }
}
