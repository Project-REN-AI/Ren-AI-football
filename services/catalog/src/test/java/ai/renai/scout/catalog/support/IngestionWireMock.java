// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.RawRecordVersion;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The WireMock of the Compose file standing in for the read API of the ingestion, answering only
 * what {@code contracts/ingestion} and {@code contracts/statsbomb-open-data} accept, written by the
 * test, never data the ingestion really served.
 */
@Tag("integration")
public final class IngestionWireMock {

  private static final int PORT = 8080;
  private static final String COMMIT = "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final Duration ADMIN_TIMEOUT = Duration.ofSeconds(10);

  private final GenericContainer<?> wiremock;
  private final HttpClient http = HttpClient.newHttpClient();

  /** Creates the WireMock, not started yet. */
  public IngestionWireMock() {
    wiremock =
        new GenericContainer<>(DockerImageName.parse(ComposeFile.root().image("wiremock")))
            .withExposedPorts(PORT)
            .waitingFor(Wait.forHttp("/__admin/health").forStatusCode(200));
  }

  /** Returns the WireMock, for the test to start and stop. */
  public GenericContainer<?> container() {
    return wiremock;
  }

  /** Returns the base URL of the read API that the WireMock serves. */
  public URI baseUrl() {
    return URI.create("http://" + wiremock.getHost() + ":" + wiremock.getMappedPort(PORT));
  }

  /** Forgets every answer the test set, so that each request answers {@code 404}. */
  public void reset() {
    admin("/__admin/reset", "");
  }

  /**
   * Answers {@code GET /raw-records?kind=matches} with one page of a Raw Record per edition, the
   * matches of the StatsBomb competition {@code competitions[i]} and season {@code seasons[i]},
   * whose latest version is {@code version}, and answers the content of that version of each with
   * {@code contents[i]}.
   *
   * @throws IllegalArgumentException if the lists differ in size, or a page or a content breaks its
   *     contract
   */
  public void keepMatches(
      List<Long> competitions, List<Long> seasons, int version, List<String> contents) {
    contents.forEach(
        content -> requireNoViolations(IngestionContract.matchesFileViolations(content)));
    keep(competitions, seasons, version, contents);
  }

  /**
   * Answers as {@link #keepMatches} with the single edition of the StatsBomb {@code competition}
   * and {@code season}, whose content {@code content} breaks the schema of a matches file, as an
   * ingestion that kept a file outside its schema.
   */
  public void keepMatchesOutsideTheSchema(
      long competition, long season, int version, String content) {
    keep(List.of(competition), List.of(season), version, List.of(content));
  }

  private void keep(
      List<Long> competitions, List<Long> seasons, int version, List<String> contents) {
    if (competitions.size() != seasons.size() || seasons.size() != contents.size()) {
      throw new IllegalArgumentException("one competition, season and content per edition");
    }
    ArrayNode items = MAPPER.createArrayNode();
    for (int i = 0; i < contents.size(); i++) {
      String content = contents.get(i);
      String id =
          UUID.nameUUIDFromBytes(
                  (competitions.get(i) + "-" + seasons.get(i)).getBytes(StandardCharsets.UTF_8))
              .toString();
      ObjectNode record =
          items
              .addObject()
              .put("id", id)
              .put("source", "statsbomb")
              .put("kind", "matches")
              .put("competition", competitions.get(i))
              .put("season", seasons.get(i));
      ObjectNode latest =
          record
              .putObject("latest")
              .put("version", version)
              .put("commit", COMMIT)
              .put("sha256", "0".repeat(64))
              .put("size", content.length());
      latest.putObject("validation").put("passed", true);
      answer("/raw-records/" + id + "/versions/" + version + "/content", 200, content);
    }
    ObjectNode page = MAPPER.createObjectNode();
    page.set("items", items);
    page.put("offset", 0).put("limit", 200).put("total", items.size());
    String body = MAPPER.writeValueAsString(page);
    requireNoViolations(IngestionContract.responseViolations("/raw-records", body));
    ObjectNode mapping = MAPPER.createObjectNode();
    ObjectNode request =
        mapping.putObject("request").put("method", "GET").put("urlPath", "/raw-records");
    request.putObject("queryParameters").putObject("kind").put("equalTo", "matches");
    response(mapping, 200, body);
    admin("/__admin/mappings", MAPPER.writeValueAsString(mapping));
  }

  /**
   * Answers the content of the version {@code lineups} of a Raw Record of lineups with {@code
   * content}.
   *
   * @throws IllegalArgumentException if {@code content} breaks the schema of a lineups file
   */
  public void keepLineups(RawRecordVersion lineups, String content) {
    requireNoViolations(IngestionContract.lineupsFileViolations(content));
    keepLineupsOutsideTheSchema(lineups, content);
  }

  /**
   * Answers as {@link #keepLineups} with {@code content} that breaks the schema of a lineups file,
   * as an ingestion that kept a file outside its schema.
   */
  public void keepLineupsOutsideTheSchema(RawRecordVersion lineups, String content) {
    answer(
        "/raw-records/" + lineups.id() + "/versions/" + lineups.version() + "/content",
        200,
        content);
  }

  /** Answers every {@code GET} with {@code status} and {@code body}, as a broken ingestion. */
  public void answerEverything(int status, String body) {
    ObjectNode mapping = MAPPER.createObjectNode();
    mapping.putObject("request").put("method", "GET").put("urlPattern", "/.*");
    response(mapping, status, body);
    admin("/__admin/mappings", MAPPER.writeValueAsString(mapping));
  }

  private void answer(String url, int status, String body) {
    ObjectNode mapping = MAPPER.createObjectNode();
    mapping.putObject("request").put("method", "GET").put("url", url);
    response(mapping, status, body);
    admin("/__admin/mappings", MAPPER.writeValueAsString(mapping));
  }

  private static void response(ObjectNode mapping, int status, String body) {
    mapping
        .putObject("response")
        .put("status", status)
        .put("body", body)
        .putObject("headers")
        .put("Content-Type", "application/json");
  }

  private static void requireNoViolations(List<String> violations) {
    if (!violations.isEmpty()) {
      throw new IllegalArgumentException("the answer breaks its contract: " + violations);
    }
  }

  private void admin(String path, String body) {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create(baseUrl() + path))
            .timeout(ADMIN_TIMEOUT)
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
    try {
      HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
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
