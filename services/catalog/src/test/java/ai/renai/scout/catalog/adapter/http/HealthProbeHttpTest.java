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
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
class HealthProbeHttpTest {

  private static final String TRACEPARENT =
      "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";
  private static final String COMPETITIONS = "/competitions?limit=10";
  private static final String REQUEST_DURATION = "http.server.request.duration";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired private FakeCatalogCache cache;
  @LocalServerPort private int port;

  @Autowired private MeterRegistry meters;

  @BeforeEach
  void forgetCachedReads() {
    cache.clear();
  }

  @ParameterizedTest
  @ValueSource(strings = {"/livez", "/readyz"})
  void probeAnswersUp(String probe) throws IOException, InterruptedException {
    assertThat(get(probe))
        .returns(200, HttpResponse::statusCode)
        .extracting(HttpResponse::body, STRING)
        .contains("\"status\":\"UP\"");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/livez", "/readyz"})
  void probeWritesNoAccessLog(String probe, CapturedOutput output)
      throws IOException, InterruptedException {
    get(probe);
    get(COMPETITIONS);

    assertThat(await().until(() -> accessLogPaths(output), paths -> !paths.isEmpty()))
        .containsExactly("/competitions");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/livez", "/readyz"})
  void probeRecordsNoRouteMetric(String probe) throws IOException, InterruptedException {
    get(probe);
    get(COMPETITIONS);

    assertThat(routeMetricUris()).contains("/competitions").doesNotContain(probe);
  }

  private HttpResponse<String> get(String pathAndQuery) throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery))
              .header("traceparent", TRACEPARENT)
              .build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }

  private List<String> routeMetricUris() {
    return meters.find(REQUEST_DURATION).meters().stream()
        .map(meter -> meter.getId().getTag("http.route"))
        .toList();
  }

  private static List<String> accessLogPaths(CapturedOutput output) {
    return output
        .getOut()
        .lines()
        .filter(line -> line.startsWith("{"))
        .map(HealthProbeHttpTest::parse)
        .filter(entry -> "request completed".equals(entry.get("message")))
        .map(entry -> String.valueOf(entry.get("url.path")))
        .toList();
  }

  private static Map<String, Object> parse(String line) {
    return JSON.readValue(line, new TypeReference<>() {});
  }
}
