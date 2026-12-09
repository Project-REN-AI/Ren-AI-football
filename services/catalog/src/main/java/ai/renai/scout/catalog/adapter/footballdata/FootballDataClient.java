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
import java.util.concurrent.CancellationException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class FootballDataClient {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final String AUTH_HEADER = "X-Auth-Token";
  private static final String INVALID_RESPONSE = "invalid-response";
  private static final int TOO_MANY_REQUESTS = 429;
  private static final int DEL = 0x7F;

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

  JsonNode get(String path, String notFound) {
    if (properties.apiKey().isBlank()) {
      throw new DataProviderFailure(
          "missing-credentials",
          "FOOTBALL_DATA_API_KEY is not set, so football-data.org is not read");
    }
    if (!properties.apiKey().chars().allMatch(FootballDataClient::isVisibleAscii)) {
      throw new DataProviderFailure(
          "invalid-configuration",
          "FOOTBALL_DATA_API_KEY has a character outside visible ASCII, such as a newline");
    }
    HttpRequest request = request(path);
    URI uri = request.uri();
    HttpResponse<String> response = send(request);
    int status = response.statusCode();
    if (status != HttpURLConnection.HTTP_OK) {
      throw new DataProviderFailure(
          failureOf(status, notFound), "football-data.org answered " + status + " to " + uri);
    }
    try {
      return MAPPER.readTree(response.body());
    } catch (JacksonException e) {
      throw new DataProviderFailure(
          INVALID_RESPONSE, "football-data.org answered no JSON to " + uri, e);
    }
  }

  private static boolean isVisibleAscii(int character) {
    return character > ' ' && character < DEL;
  }

  private HttpRequest request(String path) {
    try {
      return HttpRequest.newBuilder(URI.create(properties.baseUrl() + "/" + path))
          .timeout(properties.readTimeout())
          .header(AUTH_HEADER, properties.apiKey())
          .header("Accept", "application/json")
          .GET()
          .build();
    } catch (IllegalArgumentException e) {
      throw new DataProviderFailure(
          "invalid-configuration",
          "the base URL, the read timeout or the path " + path + " cannot make a request",
          e);
    }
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
      CancellationException cancelled =
          new CancellationException("interrupted while reading " + request.uri());
      cancelled.initCause(e);
      throw cancelled;
    }
  }

  private static String failureOf(int status, String notFound) {
    return switch (status) {
      case HttpURLConnection.HTTP_NOT_FOUND -> notFound;
      case HttpURLConnection.HTTP_BAD_REQUEST -> "invalid-credentials";
      case HttpURLConnection.HTTP_UNAUTHORIZED, HttpURLConnection.HTTP_FORBIDDEN -> "access-denied";
      case TOO_MANY_REQUESTS -> "rate-limited";
      default ->
          status >= HttpURLConnection.HTTP_INTERNAL_ERROR ? "server-error" : "unexpected-status";
    };
  }
}
