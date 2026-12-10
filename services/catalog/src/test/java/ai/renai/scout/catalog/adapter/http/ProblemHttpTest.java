// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.domain.DomainError;
import ai.renai.scout.catalog.domain.ProblemCode;
import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.assertj.core.api.ThrowingConsumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({
  FakeCatalogCache.class,
  ProblemHttpTest.FailureRoutes.class,
  ProblemHttpTest.InvalidRequestRoutes.class,
  FakeCatalogStore.class,
  FakeCatalogSyncStore.class,
  FakeClock.class,
  FakeIdGenerator.class
})
@ExtendWith(OutputCaptureExtension.class)
@Isolated
@Execution(ExecutionMode.SAME_THREAD)
class ProblemHttpTest {

  private static final Path PROBLEM_CONTRACT = Path.of("..", "..", "contracts", "problem");
  private static final Path PROBLEM_PAGES = Path.of("..", "..", "docs", "problems");
  private static final String TYPE_BASE =
      "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/";
  private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final String TRACEPARENT = "00-" + TRACE_ID + "-00f067aa0ba902b7-01";
  private static final String COMPETITIONS_ROUTE = "/competitions";
  private static final String UNKNOWN_COMPETITION =
      COMPETITIONS_ROUTE + "/01900000-0000-7000-8000-0000000000aa";
  private static final String INVALID_REQUEST = "common.invalid-request";
  private static final String BODY_ROUTE = "/invalid-requests/body";
  private static final String MISSING_PARAMETER = "The required parameter is missing.";
  private static final String WRONG_TYPE = "The value does not have the expected type.";
  private static final String OUT_OF_RANGE =
      "The value is outside the range the parameter accepts.";
  private static final String LEAKED_CAUSE =
      "db-internal:5432 refused SELECT name FROM competitions";
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Schema PROBLEM_SCHEMA =
      SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
          .getSchema(read(PROBLEM_CONTRACT.resolve("schema.json")));

  @Autowired private FakeCatalogCache cache;
  @LocalServerPort private int port;

  @BeforeEach
  void forgetCachedReads() {
    cache.clear();
  }

  @Test
  void unknownCompetitionIsTheCompetitionNotFoundProblem(CapturedOutput output)
      throws IOException, InterruptedException {
    assertThat(exchange(UNKNOWN_COMPETITION + "?token=abc", output))
        .satisfies(
            isRegisteredProblem("catalog.competition-not-found", UNKNOWN_COMPETITION),
            problemHas("detail", "No competition has the id 01900000-0000-7000-8000-0000000000aa."),
            bodyDoesNotContain("token"),
            accessLogLineHasTheTraceIdAndStatus(404),
            hasNoErrorLogLine());
  }

  @Test
  void unknownRouteIsTheNotFoundProblem(CapturedOutput output)
      throws IOException, InterruptedException {
    assertThat(exchange("/nowhere?token=abc", output))
        .satisfies(
            isRegisteredProblem("common.not-found", "/nowhere"),
            bodyDoesNotContain("token"),
            accessLogLineHasTheTraceIdAndStatus(404),
            hasNoErrorLogLine());
  }

  @Test
  void notFoundStatusRaisedByHandlerIsTheNotFoundProblem(CapturedOutput output)
      throws IOException, InterruptedException {
    assertThat(exchange("/failures/not-found", output))
        .satisfies(
            isRegisteredProblem("common.not-found", "/failures/not-found"), hasNoErrorLogLine());
  }

  @Test
  void methodTheRouteDoesNotAcceptIsTheMethodNotAllowedProblem(CapturedOutput output)
      throws IOException, InterruptedException {
    assertThat(exchange("DELETE", COMPETITIONS_ROUTE + "?limit=1", output))
        .satisfies(
            isRegisteredProblem("common.method-not-allowed", COMPETITIONS_ROUTE),
            headerIs("Allow", "GET"),
            accessLogLineHasTheTraceIdAndStatus(405),
            hasNoErrorLogLine());
  }

  @Test
  void missingQueryParameterIsAnInvalidRequestNamingIt(CapturedOutput output)
      throws IOException, InterruptedException {
    assertThat(exchange("/invalid-requests/query", output))
        .satisfies(
            isRegisteredProblem(INVALID_REQUEST, "/invalid-requests/query"),
            hasErrors(parameterError("season", MISSING_PARAMETER)),
            accessLogLineHasTheTraceIdAndStatus(400),
            hasNoErrorLogLine());
  }

  @Test
  void queryParametersOutsideTheirRangeAreAnInvalidRequestNamingEach(CapturedOutput output)
      throws IOException, InterruptedException {
    assertThat(exchange(COMPETITIONS_ROUTE + "?offset=-1&limit=201", output))
        .satisfies(
            isRegisteredProblem(INVALID_REQUEST, COMPETITIONS_ROUTE),
            hasErrors(
                parameterError("offset", OUT_OF_RANGE), parameterError("limit", OUT_OF_RANGE)),
            accessLogLineHasTheTraceIdAndStatus(400),
            hasNoErrorLogLine());
  }

  @Test
  void missingHeaderIsAnInvalidRequestNamingTheHeader(CapturedOutput output)
      throws IOException, InterruptedException {
    assertThat(exchange("/invalid-requests/header", output))
        .satisfies(
            isRegisteredProblem(INVALID_REQUEST, "/invalid-requests/header"),
            hasErrors(parameterError("X-Season", MISSING_PARAMETER)),
            accessLogLineHasTheTraceIdAndStatus(400),
            hasNoErrorLogLine());
  }

  @Test
  void pathVariableOfTheWrongTypeIsAnInvalidRequestNamingTheVariable(CapturedOutput output)
      throws IOException, InterruptedException {
    assertThat(exchange("/invalid-requests/matches/first?round=2", output))
        .satisfies(
            isRegisteredProblem(INVALID_REQUEST, "/invalid-requests/matches/first"),
            hasErrors(parameterError("matchId", WRONG_TYPE)),
            accessLogLineHasTheTraceIdAndStatus(400),
            hasNoErrorLogLine());
  }

  @Test
  void bodyMemberOfTheWrongTypeIsAnInvalidRequestPointingAtTheMember(CapturedOutput output)
      throws IOException, InterruptedException {
    assertThat(postJson(BODY_ROUTE, "{\"match\": {\"home/away\": [1, \"three\"]}}", output))
        .satisfies(
            isRegisteredProblem(INVALID_REQUEST, BODY_ROUTE),
            hasErrors(pointerError("/match/home~1away/1", WRONG_TYPE)),
            accessLogLineHasTheTraceIdAndStatus(400),
            bodyDoesNotContain("three", "Integer"),
            hasNoErrorLogLine());
  }

  @Test
  void bodyMemberOutOfRangeIsAnInvalidRequestPointingAtTheMember(CapturedOutput output)
      throws IOException, InterruptedException {
    assertThat(postJson(BODY_ROUTE, "{\"match\": {\"home/away\": [1, 99999999999]}}", output))
        .satisfies(
            isRegisteredProblem(INVALID_REQUEST, BODY_ROUTE),
            hasErrors(pointerError("/match/home~1away/1", WRONG_TYPE)),
            accessLogLineHasTheTraceIdAndStatus(400),
            hasNoErrorLogLine());
  }

  @Test
  void bodyThatIsNotJsonIsAnInvalidRequestPointingAtTheWholeBody(CapturedOutput output)
      throws IOException, InterruptedException {
    assertThat(postJson(BODY_ROUTE, "{\"match\": ", output))
        .satisfies(
            isRegisteredProblem(INVALID_REQUEST, BODY_ROUTE),
            hasErrors(pointerError("", "The body is missing or is not valid JSON.")),
            accessLogLineHasTheTraceIdAndStatus(400),
            hasNoErrorLogLine());
  }

  @Test
  void unexpectedFailureIsAnInternalErrorThatLeaksNothing(CapturedOutput output)
      throws IOException, InterruptedException {
    assertThat(exchange("/failures/unexpected?token=abc", output))
        .satisfies(
            isRegisteredProblem("common.internal-error", "/failures/unexpected"),
            bodyDoesNotContain(
                LEAKED_CAUSE,
                "db-internal",
                LeakyFailureException.class.getSimpleName(),
                "at ai.renai",
                "token"),
            errorLineHas("exception.type", LeakyFailureException.class.getName()),
            errorLineHas("exception.message", LEAKED_CAUSE),
            exchange ->
                assertThat(singleErrorLine(exchange.output()).get("exception.stacktrace"))
                    .asString()
                    .contains("failUnexpectedly"));
  }

  @Test
  void domainErrorWithoutMappingIsAnInternalErrorLoggedWithItsCode(CapturedOutput output)
      throws IOException, InterruptedException {
    assertThat(exchange("/failures/unmapped-domain-error", output))
        .satisfies(
            isRegisteredProblem("common.internal-error", "/failures/unmapped-domain-error"),
            bodyDoesNotContain("never-mapped", "this rule has no problem mapping"),
            errorLineHas("problem.code", "catalog.never-mapped"));
  }

  @Test
  void serverErrorSpringMvcRaisesItselfIsAnInternalErrorLoggedWithItsCause(CapturedOutput output)
      throws IOException, InterruptedException {
    assertThat(exchange("/failures/missing-path-variable", output))
        .satisfies(
            isRegisteredProblem("common.internal-error", "/failures/missing-path-variable"),
            bodyDoesNotContain(MissingPathVariableException.class.getSimpleName(), "absent"),
            errorLineHas("exception.type", MissingPathVariableException.class.getName()));
  }

  private static ThrowingConsumer<Exchange> isRegisteredProblem(String code, String instance) {
    Map<String, Object> registered = registeredProblem(code);
    return exchange -> {
      HttpResponse<String> response = exchange.response();
      assertThat(response.headers().firstValue("Content-Type"))
          .isEqualTo(Optional.of("application/problem+json"));
      assertThat(PROBLEM_SCHEMA.validate(response.body(), InputFormat.JSON)).isEmpty();
      assertThat(exchange.problem())
          .containsEntry("code", code)
          .containsEntry("status", response.statusCode())
          .containsEntry("status", registered.get("status"))
          .containsEntry("title", registered.get("title"))
          .containsEntry("type", TYPE_BASE + code + ".md")
          .containsEntry("traceId", TRACE_ID)
          .containsEntry("instance", instance);
      assertThat(PROBLEM_PAGES.resolve(code + ".md")).isRegularFile();
    };
  }

  private static ThrowingConsumer<Exchange> problemHas(String member, Object value) {
    return exchange -> assertThat(exchange.problem()).containsEntry(member, value);
  }

  private static ThrowingConsumer<Exchange> headerIs(String name, String value) {
    return exchange ->
        assertThat(exchange.response().headers().allValues(name)).containsExactly(value);
  }

  @SafeVarargs
  private static ThrowingConsumer<Exchange> hasErrors(Map<String, String>... errors) {
    return exchange -> assertThat(exchange.problem()).containsEntry("errors", List.of(errors));
  }

  private static Map<String, String> parameterError(String parameter, String detail) {
    return Map.of("parameter", parameter, "detail", detail);
  }

  private static Map<String, String> pointerError(String pointer, String detail) {
    return Map.of("pointer", pointer, "detail", detail);
  }

  private static ThrowingConsumer<Exchange> bodyDoesNotContain(String... leaks) {
    return exchange -> assertThat(exchange.response().body()).doesNotContain(leaks);
  }

  private static ThrowingConsumer<Exchange> accessLogLineHasTheTraceIdAndStatus(int status) {
    return exchange ->
        assertThat(accessLogLine(exchange.output()))
            .containsEntry("trace_id", TRACE_ID)
            .containsEntry("http.response.status_code", status);
  }

  private static ThrowingConsumer<Exchange> hasNoErrorLogLine() {
    return exchange -> {
      accessLogLine(exchange.output());
      assertThat(logLines(exchange.output())).noneMatch(line -> "ERROR".equals(line.get("level")));
    };
  }

  private static ThrowingConsumer<Exchange> errorLineHas(String attribute, Object value) {
    return exchange ->
        assertThat(singleErrorLine(exchange.output()))
            .containsEntry("trace_id", TRACE_ID)
            .containsEntry(attribute, value);
  }

  private static Map<String, Object> registeredProblem(String code) {
    Map<String, List<Map<String, Object>>> registry =
        YAMLMapper.builder()
            .build()
            .readValue(read(PROBLEM_CONTRACT.resolve("codes.yaml")), new TypeReference<>() {});
    return Objects.requireNonNull(registry.get("codes")).stream()
        .filter(entry -> code.equals(entry.get("code")))
        .findFirst()
        .orElseThrow();
  }

  private static String read(Path path) {
    try {
      return Files.readString(path);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private Exchange exchange(String pathAndQuery, CapturedOutput output)
      throws IOException, InterruptedException {
    return exchange("GET", pathAndQuery, output);
  }

  private Exchange exchange(String method, String pathAndQuery, CapturedOutput output)
      throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpRequest request =
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery))
              .header("traceparent", TRACEPARENT)
              .method(method, HttpRequest.BodyPublishers.noBody())
              .build();
      return new Exchange(client.send(request, HttpResponse.BodyHandlers.ofString()), output);
    }
  }

  private Exchange postJson(String path, String jsonBody, CapturedOutput output)
      throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpRequest request =
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
              .header("traceparent", TRACEPARENT)
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
              .build();
      return new Exchange(client.send(request, HttpResponse.BodyHandlers.ofString()), output);
    }
  }

  private record Exchange(HttpResponse<String> response, CapturedOutput output) {

    Map<String, Object> problem() {
      return JSON.readValue(response.body(), new TypeReference<>() {});
    }
  }

  private static Map<String, Object> accessLogLine(CapturedOutput output) {
    List<Map<String, Object>> lines =
        await()
            .until(
                () ->
                    logLines(output).stream()
                        .filter(line -> "request completed".equals(line.get("message")))
                        .toList(),
                found -> !found.isEmpty());
    assertThat(lines).hasSize(1);
    return lines.getFirst();
  }

  private static Map<String, Object> singleErrorLine(CapturedOutput output) {
    accessLogLine(output);
    List<Map<String, Object>> lines =
        logLines(output).stream().filter(line -> "ERROR".equals(line.get("level"))).toList();
    assertThat(lines).hasSize(1);
    return lines.getFirst();
  }

  private static List<Map<String, Object>> logLines(CapturedOutput output) {
    return output
        .getOut()
        .lines()
        .filter(line -> line.startsWith("{"))
        .map(line -> JSON.readValue(line, new TypeReference<Map<String, Object>>() {}))
        .toList();
  }

  @RestController
  static class FailureRoutes {

    @GetMapping("/failures/unexpected")
    String failUnexpectedly() {
      throw new LeakyFailureException(LEAKED_CAUSE);
    }

    @GetMapping("/failures/missing-path-variable")
    String failWithMissingPathVariable(@PathVariable String absent) {
      return absent;
    }

    @GetMapping("/failures/not-found")
    String failWithNotFoundStatus() {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "competition gone");
    }

    @GetMapping("/failures/unmapped-domain-error")
    String failWithUnmappedDomainError() {
      throw new UnmappedDomainError();
    }
  }

  @RestController
  static class InvalidRequestRoutes {

    @GetMapping("/invalid-requests/query")
    String requireQueryParameter(@RequestParam String season) {
      return season;
    }

    @GetMapping("/invalid-requests/header")
    String requireHeader(@RequestHeader("X-Season") String season) {
      return season;
    }

    @GetMapping("/invalid-requests/matches/{matchId}")
    long requireNumericPathVariable(@PathVariable long matchId) {
      return matchId;
    }

    @PostMapping(BODY_ROUTE)
    MatchRequest requireBody(@RequestBody MatchRequest request) {
      return request;
    }
  }

  record MatchRequest(Score match) {}

  record Score(@JsonProperty("home/away") List<Integer> homeAway) {}

  static class LeakyFailureException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    LeakyFailureException(String message) {
      super(message);
    }
  }

  static class UnmappedDomainError extends DomainError {
    private static final long serialVersionUID = 1L;

    UnmappedDomainError() {
      super(new ProblemCode("catalog.never-mapped"), "this rule has no problem mapping");
    }
  }
}
