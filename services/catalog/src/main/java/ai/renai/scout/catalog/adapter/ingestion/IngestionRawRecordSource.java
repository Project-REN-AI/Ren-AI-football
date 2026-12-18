// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.ingestion;

import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.RawRecordFailure;
import ai.renai.scout.catalog.domain.RawRecordSource;
import ai.renai.scout.catalog.domain.SourceEdition;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link RawRecordSource} over the read API of the ingestion, as {@code contracts/ingestion}
 * describes it: it finds the Raw Record of the matches of the edition of the batch in {@code GET
 * /raw-records?kind=matches}, reads its latest version and translates the match of the batch, the
 * anti-corruption layer of the matches file of the StatsBomb Open Data ({@code
 * contracts/statsbomb-open-data/matches.schema.json}). The {@code match_date} is the local date of
 * the match and, with no time zone in the file, the {@code kick_off} is taken in UTC; the names of
 * the teams are kept as the file writes them, and the dates of the edition are the first and the
 * last {@code match_date} of the file. It then reads the version of the lineups Raw Record the
 * batch names and translates the squad of each team, the anti-corruption layer of the lineups file
 * ({@code contracts/statsbomb-open-data/lineups.schema.json}): each player by its {@code player_id}
 * with its {@code player_name}, the {@code name} of its {@code country} as the nationality and no
 * date of birth, the {@code jersey_number} as the shirt number and the {@code position} of the
 * first of its {@code positions}, the one it started the match in or came on at. An answer other
 * than {@code 200}, one that cannot be read, one without the edition or the match, a lineups file
 * outside its schema, a match or a player that lacks a field the catalog needs or carries it with
 * another type ({@code missing-field}, never a value made up in its place), lineups of a team
 * outside the match ({@code team-not-in-match}), more than one lineup of a team ({@code
 * duplicate-lineup}) or none of a team of the match ({@code lineup-missing}) is a {@link
 * RawRecordFailure}.
 */
public final class IngestionRawRecordSource implements RawRecordSource {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final int PAGE_SIZE = 200;

  private final IngestionProperties.Api properties;
  private final HttpClient http;

  /** Reads the read API of the ingestion as {@code properties} configure it. */
  public IngestionRawRecordSource(IngestionProperties.Api properties) {
    this.properties = properties;
    this.http =
        HttpClient.newBuilder()
            .connectTimeout(properties.connectTimeout())
            .proxy(ProxySelector.getDefault())
            .build();
  }

  @Override
  public RawMatch match(IngestionBatchIngested batch) {
    JsonNode record = matchesRecord(batch.edition());
    JsonNode matches =
        get(
            "raw-records/"
                + record.path("id").asString()
                + "/versions/"
                + record.path("latest").path("version").asString()
                + "/content");
    RawMatch match = StatsBombMatches.translate(matches, batch.match());
    JsonNode lineups =
        get(
            "raw-records/"
                + batch.lineups().id()
                + "/versions/"
                + batch.lineups().version()
                + "/content");
    return StatsBombLineups.translate(lineups, match);
  }

  private JsonNode matchesRecord(SourceEdition edition) {
    int offset = 0;
    long total;
    do {
      JsonNode page = get("raw-records?kind=matches&offset=" + offset + "&limit=" + PAGE_SIZE);
      for (JsonNode record : page.path("items")) {
        if (record.path("competition").asString().equals(edition.competition().id())
            && record.path("season").asString().equals(edition.season().id())) {
          return record;
        }
      }
      total = page.path("total").asLong();
      offset += PAGE_SIZE;
    } while (offset < total);
    throw new RawRecordFailure(
        "matches-not-kept", "the ingestion keeps no Raw Record of the matches of " + edition);
  }

  private JsonNode get(String path) {
    String base = properties.baseUrl().toString();
    URI uri = URI.create((base.endsWith("/") ? base : base + "/") + path);
    HttpRequest request =
        HttpRequest.newBuilder(uri)
            .timeout(properties.readTimeout())
            .header("Accept", "application/json")
            .GET()
            .build();
    HttpResponse<String> response;
    try {
      response = http.send(request, HttpResponse.BodyHandlers.ofString());
    } catch (IOException e) {
      throw new RawRecordFailure("unreachable", "the ingestion did not answer " + uri, e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new RawRecordFailure("interrupted", "interrupted while reading " + uri, e);
    }
    if (response.statusCode() != HttpURLConnection.HTTP_OK) {
      throw new RawRecordFailure(
          "unexpected-status", "the ingestion answered " + response.statusCode() + " to " + uri);
    }
    try {
      return MAPPER.readTree(response.body());
    } catch (JacksonException e) {
      throw new RawRecordFailure(
          "invalid-response", "the ingestion answered " + uri + " with no JSON", e);
    }
  }
}
