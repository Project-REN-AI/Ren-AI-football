// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.STRING;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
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
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
@Import({
  FakeCatalogCache.class,
  FakeCatalogStore.class,
  FakeCatalogSyncStore.class,
  FakeClock.class,
  FakeIdGenerator.class
})
@Isolated
@Execution(ExecutionMode.SAME_THREAD)
class TraceLogHttpTest {

  private static final String COMPETITIONS = "/competitions?limit=10";
  private static final String TRACE_ID = "0af7651916cd43dd8448eb211c80319c";
  private static final String PARENT_SPAN_ID = "b7ad6b7169203331";
  private static final String TRACEPARENT = "00-" + TRACE_ID + "-" + PARENT_SPAN_ID + "-01";
  private static final Pattern RFC3339_UTC =
      Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z");
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired private FakeCatalogCache cache;
  @LocalServerPort private int port;

  @BeforeEach
  void forgetCachedReads() {
    cache.clear();
  }

  @Test
  void accessLogLineCarriesTheTraceIdOfTheReceivedTraceparent(CapturedOutput output)
      throws IOException, InterruptedException {
    send(request(COMPETITIONS).header("traceparent", TRACEPARENT));

    assertThat(singleAccessLogLine(output))
        .containsEntry("trace_id", TRACE_ID)
        .extractingByKey("span_id", STRING)
        .matches("[0-9a-f]{16}")
        .isNotEqualTo(PARENT_SPAN_ID);
  }

  @Test
  void accessLogLineIsJsonWithTheServiceLevelTimestampAndRequestAttributes(CapturedOutput output)
      throws IOException, InterruptedException {
    send(request(COMPETITIONS));

    assertThat(singleAccessLogLine(output))
        .containsEntry("service", "catalog")
        .containsEntry("level", "INFO")
        .containsEntry("http.request.method", "GET")
        .containsEntry("url.path", "/competitions")
        .containsEntry("http.response.status_code", 200)
        .extractingByKey("timestamp", STRING)
        .matches(RFC3339_UTC);
  }

  @Test
  void requestWithoutTraceparentStartsFreshTrace(CapturedOutput output)
      throws IOException, InterruptedException {
    send(request(COMPETITIONS));

    assertThat(singleAccessLogLine(output))
        .extractingByKey("trace_id", STRING)
        .matches("[0-9a-f]{32}")
        .isNotEqualTo("0".repeat(32));
  }

  @Test
  void neverLogsTheRequestBodyOrTheAuthorizationHeader(CapturedOutput output)
      throws IOException, InterruptedException {
    send(
        request(COMPETITIONS)
            .header("Authorization", "Bearer top-secret-token")
            .method("GET", HttpRequest.BodyPublishers.ofString("secret-body")));

    singleAccessLogLine(output);
    assertThat(output.getOut()).doesNotContain("top-secret-token").doesNotContain("secret-body");
  }

  private HttpRequest.Builder request(String pathAndQuery) {
    return HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery));
  }

  private static void send(HttpRequest.Builder request) throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      client.send(request.build(), HttpResponse.BodyHandlers.discarding());
    }
  }

  private static Map<String, Object> singleAccessLogLine(CapturedOutput output) {
    List<Map<String, Object>> lines =
        await().until(() -> accessLogLines(output), found -> !found.isEmpty());
    assertThat(lines).hasSize(1);
    return lines.getFirst();
  }

  private static List<Map<String, Object>> accessLogLines(CapturedOutput output) {
    return output
        .getOut()
        .lines()
        .filter(line -> line.startsWith("{"))
        .map(TraceLogHttpTest::parse)
        .filter(line -> "request completed".equals(line.get("message")))
        .toList();
  }

  private static Map<String, Object> parse(String line) {
    return JSON.readValue(line, new TypeReference<>() {});
  }
}
