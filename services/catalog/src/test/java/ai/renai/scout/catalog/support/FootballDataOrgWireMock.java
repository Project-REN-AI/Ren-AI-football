// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The WireMock of the Compose file standing in for the v4 API of football-data.org, answering what
 * the test writes by hand from the documentation of that API, never data it really served.
 */
@Tag("integration")
public final class FootballDataOrgWireMock {

  private static final int PORT = 8080;
  private static final String AUTH = "X-Auth-Token";
  private static final String HEADERS = "headers";
  private static final String REQUEST = "request";
  private static final String RESPONSE = "response";
  private static final String MAPPINGS = "/__admin/mappings";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final Duration ADMIN_TIMEOUT = Duration.ofSeconds(10);

  private final GenericContainer<?> wiremock;
  private final HttpClient http = HttpClient.newHttpClient();

  /** Creates the WireMock, not started yet. */
  public FootballDataOrgWireMock() {
    wiremock =
        new GenericContainer<>(DockerImageName.parse(ComposeFile.root().image("wiremock")))
            .withExposedPorts(PORT)
            .waitingFor(Wait.forHttp("/__admin/health").forStatusCode(200));
  }

  /** Returns the WireMock, for the test to start and stop. */
  public GenericContainer<?> container() {
    return wiremock;
  }

  /** Returns the base URL of the v4 API that the WireMock serves. */
  public URI baseUrl() {
    return URI.create("http://" + wiremock.getHost() + ":" + wiremock.getMappedPort(PORT) + "/v4");
  }

  /** Forgets every answer the test set, so that each request answers {@code 404}. */
  public void reset() {
    admin("/__admin/reset", "");
  }

  /**
   * Rejects, as football-data.org does, every request that does not carry {@code apiKey} in {@code
   * X-Auth-Token}: {@code 403} without the header, {@code 400} with another key.
   */
  public void rejectKeysOtherThan(String apiKey) {
    ObjectNode absent =
        rejection(
            HttpURLConnection.HTTP_FORBIDDEN, "The resource you are looking for is restricted.");
    absent.withObject("/request").putObject(HEADERS).putObject(AUTH).put("absent", true);
    admin(MAPPINGS, MAPPER.writeValueAsString(absent));
    ObjectNode another =
        rejection(HttpURLConnection.HTTP_BAD_REQUEST, "Your API token is invalid.");
    another.withObject("/request").putObject(HEADERS).putObject(AUTH).put("doesNotMatch", apiKey);
    admin(MAPPINGS, MAPPER.writeValueAsString(another));
  }

  private static ObjectNode rejection(int status, String message) {
    ObjectNode mapping = MAPPER.createObjectNode();
    mapping.putObject(REQUEST).put("method", "GET").put("urlPattern", "/v4/.*");
    ObjectNode body = MAPPER.createObjectNode().put("message", message).put("errorCode", status);
    mapping.putObject(RESPONSE).put("status", status).put("body", MAPPER.writeValueAsString(body));
    return mapping;
  }

  /**
   * Answers {@code GET /v4/competitions/{code}} that carries {@code apiKey} in {@code X-Auth-Token}
   * with {@code status} and {@code body}, delayed by {@code delay}.
   */
  public void answerCompetition(
      String code, String apiKey, int status, String body, Duration delay) {
    answerCompetition(code, apiKey, status, body, delay, Map.of());
  }

  /**
   * Answers {@code GET /v4/competitions/{code}} that carries {@code apiKey} in {@code X-Auth-Token}
   * with {@code status}, {@code body} and {@code headers}, delayed by {@code delay}.
   */
  public void answerCompetition(
      String code,
      String apiKey,
      int status,
      String body,
      Duration delay,
      Map<String, String> headers) {
    answerInTurn(competition(code), apiKey, List.of(new Answer(status, body, delay, headers)));
  }

  /**
   * Answers each {@code GET /v4/competitions/{code}} that carries {@code apiKey} in {@code
   * X-Auth-Token} with the next of {@code answers}, in turn, and every one after the last with the
   * last.
   *
   * @throws IllegalArgumentException if {@code answers} is empty
   */
  public void answerCompetitionInTurn(String code, String apiKey, List<Answer> answers) {
    answerInTurn(competition(code), apiKey, answers);
  }

  /**
   * Answers {@code GET /v4/competitions/{code}/matches} that carries {@code apiKey} in {@code
   * X-Auth-Token} with {@code status} and {@code body}.
   */
  public void answerMatches(String code, String apiKey, int status, String body) {
    answerInTurn(competition(code) + "/matches", apiKey, List.of(Answer.of(status, body)));
  }

  private static String competition(String code) {
    return "/v4/competitions/" + code;
  }

  private void answerInTurn(String url, String apiKey, List<Answer> answers) {
    if (answers.isEmpty()) {
      throw new IllegalArgumentException("at least one answer for " + url);
    }
    for (int turn = 0; turn < answers.size(); turn++) {
      ObjectNode mapping = mapping(url, apiKey);
      mapping.put("scenarioName", url);
      mapping.put("requiredScenarioState", turn == 0 ? "Started" : "turn-" + turn);
      if (turn + 1 < answers.size()) {
        mapping.put("newScenarioState", "turn-" + (turn + 1));
      }
      Answer answer = answers.get(turn);
      ObjectNode response = mapping.putObject(RESPONSE);
      response.put("status", answer.status());
      response.put("body", answer.body());
      response.put("fixedDelayMilliseconds", answer.delay().toMillis());
      ObjectNode responseHeaders =
          response.putObject(HEADERS).put("Content-Type", "application/json");
      answer.headers().forEach(responseHeaders::put);
      admin(MAPPINGS, MAPPER.writeValueAsString(mapping));
    }
  }

  private static ObjectNode mapping(String url, String apiKey) {
    ObjectNode mapping = MAPPER.createObjectNode();
    ObjectNode request = mapping.putObject(REQUEST);
    request.put("method", "GET");
    request.put("url", url);
    request.putObject(HEADERS).putObject(AUTH).put("equalTo", apiKey);
    return mapping;
  }

  /**
   * One answer of the v4 API: its {@code status}, {@code body} and {@code headers}, after {@code
   * delay}.
   */
  public record Answer(int status, String body, Duration delay, Map<String, String> headers) {

    /** Returns the answer with {@code status} and {@code body}, at once and without headers. */
    public static Answer of(int status, String body) {
      return new Answer(status, body, Duration.ZERO, Map.of());
    }
  }

  /**
   * Resets the connection of each {@code GET /v4/competitions/{code}} that carries {@code apiKey},
   * as a Data Provider that cannot be reached.
   */
  public void resetConnection(String code, String apiKey) {
    ObjectNode mapping = mapping(competition(code), apiKey);
    mapping.putObject(RESPONSE).put("fault", "CONNECTION_RESET_BY_PEER");
    admin(MAPPINGS, MAPPER.writeValueAsString(mapping));
  }

  private void admin(String path, String body) {
    HttpRequest request =
        HttpRequest.newBuilder(
                URI.create(
                    "http://" + wiremock.getHost() + ":" + wiremock.getMappedPort(PORT) + path))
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
