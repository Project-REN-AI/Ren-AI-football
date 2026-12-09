// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import ai.renai.scout.catalog.domain.DataProviderFailure;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads one resource of the v4 API of football-data.org, with the key in {@code X-Auth-Token}, and
 * turns each way the call can go wrong into a {@link DataProviderFailure}.
 */
final class FootballDataClient {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final String AUTH_HEADER = "X-Auth-Token";
  private static final String INVALID_RESPONSE = "invalid-response";
  private static final int TOO_MANY_REQUESTS = 429;

  private final FootballDataProperties properties;
  private final HttpClient http;

  FootballDataClient(FootballDataProperties properties) {
    this.properties = properties;
    this.http =
        HttpClient.newBuilder()
            .connectTimeout(properties.connectTimeout())
            .proxy(ProxySelector.getDefault())
            .build();
  }

  JsonNode get(String path) {
    if (properties.apiKey().isBlank()) {
      throw new DataProviderFailure(
          "missing-credentials",
          "FOOTBALL_DATA_API_KEY is not set, so football-data.org is not read");
    }
    URI uri = URI.create(properties.baseUrl() + "/" + path);
    HttpRequest request =
        HttpRequest.newBuilder(uri)
            .timeout(properties.readTimeout())
            .header(AUTH_HEADER, properties.apiKey())
            .header("Accept", "application/json")
            .GET()
            .build();
    HttpResponse<String> response = send(request);
    int status = response.statusCode();
    if (status != HttpURLConnection.HTTP_OK) {
      throw new DataProviderFailure(
          failureOf(status), "football-data.org answered " + status + " to " + uri);
    }
    try {
      return MAPPER.readTree(response.body());
    } catch (JacksonException e) {
      throw new DataProviderFailure(
          INVALID_RESPONSE, "football-data.org answered no JSON to " + uri, e);
    }
  }

  static DataProviderFailure invalidResponse(String expected, JsonNode found) {
    return new DataProviderFailure(
        INVALID_RESPONSE,
        "football-data.org answered without " + expected + ", found " + found.getNodeType());
  }

  private HttpResponse<String> send(HttpRequest request) {
    try {
      return http.send(request, HttpResponse.BodyHandlers.ofString());
    } catch (HttpTimeoutException e) {
      throw new DataProviderFailure("timeout", "no answer in time from " + request.uri(), e);
    } catch (IOException e) {
      throw new DataProviderFailure("unreachable", "could not reach " + request.uri(), e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new DataProviderFailure("interrupted", "interrupted while reading " + request.uri(), e);
    }
  }

  private static String failureOf(int status) {
    return switch (status) {
      case HttpURLConnection.HTTP_NOT_FOUND -> "unknown-competition";
      case HttpURLConnection.HTTP_UNAUTHORIZED, HttpURLConnection.HTTP_FORBIDDEN -> "access-denied";
      case TOO_MANY_REQUESTS -> "rate-limited";
      default ->
          status >= HttpURLConnection.HTTP_INTERNAL_ERROR ? "server-error" : "unexpected-status";
    };
  }
}
