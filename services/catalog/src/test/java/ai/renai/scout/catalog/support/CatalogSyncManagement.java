// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** The Catalog Sync of a running service, driven through its management {@code port}. */
public record CatalogSyncManagement(int port) {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final Duration SYNC_DEADLINE = Duration.ofSeconds(10);
  private static final int SYNC_IN_PROGRESS = 409;

  /**
   * Starts the sync of every configured competition, once the sync before it has released the lock,
   * and returns its id.
   */
  public String startSync() {
    return String.valueOf(
        body(await()
                .atMost(SYNC_DEADLINE)
                .until(
                    () ->
                        send(
                            "/sync",
                            HttpRequest.newBuilder().POST(HttpRequest.BodyPublishers.noBody())),
                    response -> response.statusCode() != SYNC_IN_PROGRESS))
            .get("id"));
  }

  /** Waits for the sync with {@code id} to finish and returns its body. */
  public Map<String, Object> finished(String id) {
    return await()
        .atMost(SYNC_DEADLINE)
        .until(
            () -> body(send("/sync/" + id, HttpRequest.newBuilder())),
            sync -> sync.containsKey("finishedAt"));
  }

  private HttpResponse<String> send(String path, HttpRequest.Builder request)
      throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          request.uri(URI.create("http://localhost:" + port + path)).build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }

  private static Map<String, Object> body(HttpResponse<String> response) {
    return MAPPER.readValue(response.body(), new TypeReference<>() {});
  }
}
