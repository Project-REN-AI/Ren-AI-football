// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.acceptance;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

final class StubServer {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  private final String baseUrl;

  StubServer(String baseUrl) {
    this.baseUrl = baseUrl;
  }

  void reset() {
    admin("/__admin/reset", "");
  }

  void answer(String path, Map<String, String> query, Map<String, String> headers, String body) {
    ObjectNode mapping = JSON.createObjectNode();
    ObjectNode request = mapping.putObject("request").put("method", "GET").put("urlPath", path);
    if (!query.isEmpty()) {
      ObjectNode parameters = request.putObject("queryParameters");
      query.forEach((name, value) -> parameters.putObject(name).put("equalTo", value));
    }
    if (!headers.isEmpty()) {
      ObjectNode required = request.putObject("headers");
      headers.forEach((name, value) -> required.putObject(name).put("equalTo", value));
    }
    mapping
        .putObject("response")
        .put("status", 200)
        .put("body", body)
        .putObject("headers")
        .put("Content-Type", "application/json");
    admin("/__admin/mappings", JSON.writeValueAsString(mapping));
  }

  private void admin(String path, String body) {
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpResponse<String> response =
          client.send(
              HttpRequest.newBuilder(URI.create(baseUrl + path))
                  .timeout(TIMEOUT)
                  .POST(HttpRequest.BodyPublishers.ofString(body))
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() >= HttpURLConnection.HTTP_MULT_CHOICE) {
        throw new IllegalStateException(
            "WireMock answered " + response.statusCode() + " to " + path + ": " + response.body());
      }
    } catch (IOException e) {
      throw new IllegalStateException("could not reach WireMock at " + path, e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted while reaching WireMock at " + path, e);
    }
  }
}
