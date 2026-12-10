// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import io.micrometer.registry.otlp.OtlpMetricsSender;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.proto.collector.metrics.v1.ExportMetricsServiceRequest;
import io.opentelemetry.proto.common.v1.AnyValue;
import io.opentelemetry.proto.common.v1.KeyValue;
import io.opentelemetry.proto.metrics.v1.HistogramDataPoint;
import io.opentelemetry.proto.metrics.v1.Metric;
import io.opentelemetry.proto.metrics.v1.ResourceMetrics;
import io.opentelemetry.sdk.logs.data.LogRecordData;
import io.opentelemetry.sdk.testing.exporter.InMemoryLogRecordExporter;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "management.otlp.metrics.export.url=http://otlp.invalid:4318/v1/metrics",
      "management.otlp.metrics.export.step=200ms"
    })
@Import({
  FakeCatalogCache.class,
  FakeCatalogStore.class,
  FakeCatalogSyncStore.class,
  FakeClock.class,
  FakeIdGenerator.class
})
@Isolated
@Execution(ExecutionMode.SAME_THREAD)
class OtlpExportHttpTest {

  private static final String REQUEST_DURATION = "http.server.request.duration";
  private static final String COMPETITIONS_ROUTE = "/competitions";
  private static final String COMPETITIONS_REQUEST = "/competitions?limit=10";
  private static final String PARAMETERIZED_ROUTE = "/echoes/{value}";
  private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final String TRACEPARENT = "00-" + TRACE_ID + "-00f067aa0ba902b7-01";
  private static final Value<String> ACCESS_LOG_BODY = Value.of("request completed");

  @Autowired private FakeCatalogCache cache;
  @LocalServerPort private int port;
  @Autowired private CapturingMetricsSender metrics;
  @Autowired private InMemoryLogRecordExporter logs;

  @BeforeEach
  void forgetEarlierExports() {
    cache.clear();
    metrics.reset();
    logs.reset();
  }

  @Test
  void requestDurationIsRecordedByRouteTemplateMethodAndStatus()
      throws IOException, InterruptedException {
    send("/echoes/Ren%20Football");

    assertThat(requestDurationPoint(PARAMETERIZED_ROUTE))
        .containsEntry("http.route", PARAMETERIZED_ROUTE)
        .containsEntry("http.request.method", "GET")
        .containsEntry("http.response.status_code", "200");
  }

  @Test
  void requestDurationIsInSeconds() throws IOException, InterruptedException {
    send(COMPETITIONS_REQUEST);

    assertThat(metricsNamed(latestExportWithRoutes(COMPETITIONS_ROUTE), REQUEST_DURATION))
        .extracting(Metric::getUnit)
        .containsOnly("seconds");
  }

  @Test
  void requestDurationNeverCarriesTheRawPathNorTheQueryString()
      throws IOException, InterruptedException {
    send("/echoes/Ren%20Football");
    send("/competitions?offset=1");

    assertThat(
            metricsNamed(
                latestExportWithRoutes(PARAMETERIZED_ROUTE, COMPETITIONS_ROUTE), REQUEST_DURATION))
        .flatMap(metric -> metric.getHistogram().getDataPointsList())
        .flatMap(point -> attributes(point.getAttributesList()).values())
        .noneMatch(value -> value.contains("Ren Football") || value.contains("offset"));
  }

  @Test
  void requestDurationIsTheOnlyHttpMetricAndTheRestIsJvmRuntimeOrOfTheCache()
      throws IOException, InterruptedException {
    send(COMPETITIONS_REQUEST);

    List<String> names =
        metricNames(latestExportWithRoutes(COMPETITIONS_ROUTE)).stream()
            .filter(name ->
                !name.startsWith("jvm.")
                    && !name.startsWith("process.")
                    && !name.startsWith("catalog.cache."))
            .toList();
    assertThat(names).containsOnly(REQUEST_DURATION);
  }

  @Test
  void jvmRuntimeMetricsAreExported() throws IOException, InterruptedException {
    send(COMPETITIONS_REQUEST);

    assertThat(metricNames(latestExportWithRoutes(COMPETITIONS_ROUTE)))
        .contains("jvm.memory.used", "jvm.threads.live", "jvm.classes.loaded", "process.cpu.usage");
  }

  @Test
  void metricsCarryTheServiceName() throws IOException, InterruptedException {
    send(COMPETITIONS_REQUEST);

    assertThat(latestExportWithRoutes(COMPETITIONS_ROUTE).getResourceMetricsList())
        .extracting(resource -> attributes(resource.getResource().getAttributesList()))
        .extracting(attributes -> attributes.get("service.name"))
        .containsOnly("catalog");
  }

  @Test
  void accessLogIsBridgedToTheLogExporterWithTheRequestTraceId()
      throws IOException, InterruptedException {
    send(COMPETITIONS_REQUEST);

    LogRecordData accessLog =
        await()
            .atMost(Duration.ofSeconds(10))
            .until(
                () ->
                    logs.getFinishedLogRecordItems().stream()
                        .filter(log -> ACCESS_LOG_BODY.equals(log.getBodyValue()))
                        .findFirst()
                        .orElse(null),
                Objects::nonNull);
    assertThat(accessLog)
        .extracting(
            log -> log.getSpanContext().getTraceId(),
            log -> log.getResource().getAttribute(AttributeKey.stringKey("service.name")))
        .containsExactly(TRACE_ID, "catalog");
  }

  private void send(String pathAndQuery) throws IOException, InterruptedException {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery))
            .header("traceparent", TRACEPARENT)
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      client.send(request, HttpResponse.BodyHandlers.discarding());
    }
  }

  private Map<String, String> requestDurationPoint(String route) {
    List<HistogramDataPoint> points =
        metricsNamed(latestExportWithRoutes(route), REQUEST_DURATION).stream()
            .flatMap(metric -> metric.getHistogram().getDataPointsList().stream())
            .filter(point -> route.equals(attributes(point.getAttributesList()).get("http.route")))
            .toList();
    assertThat(points).singleElement().extracting(HistogramDataPoint::getCount).isNotEqualTo(0L);
    return attributes(points.getFirst().getAttributesList());
  }

  private ExportMetricsServiceRequest latestExportWithRoutes(String... routes) {
    return await()
        .atMost(Duration.ofSeconds(10))
        .until(
            () -> metrics.latest().filter(export -> routesOf(export).containsAll(List.of(routes))),
            Optional::isPresent)
        .orElseThrow();
  }

  private static List<String> routesOf(ExportMetricsServiceRequest export) {
    return metricsNamed(export, REQUEST_DURATION).stream()
        .flatMap(metric -> metric.getHistogram().getDataPointsList().stream())
        .map(point -> attributes(point.getAttributesList()).get("http.route"))
        .filter(Objects::nonNull)
        .toList();
  }

  private static List<Metric> metricsNamed(ExportMetricsServiceRequest export, String name) {
    return allMetrics(export).stream().filter(metric -> name.equals(metric.getName())).toList();
  }

  private static List<String> metricNames(ExportMetricsServiceRequest export) {
    return allMetrics(export).stream().map(Metric::getName).distinct().toList();
  }

  private static List<Metric> allMetrics(ExportMetricsServiceRequest export) {
    return export.getResourceMetricsList().stream()
        .map(ResourceMetrics::getScopeMetricsList)
        .flatMap(List::stream)
        .flatMap(scope -> scope.getMetricsList().stream())
        .toList();
  }

  private static Map<String, String> attributes(List<KeyValue> keyValues) {
    return keyValues.stream()
        .collect(Collectors.toMap(KeyValue::getKey, keyValue -> text(keyValue.getValue())));
  }

  private static String text(AnyValue value) {
    return switch (value.getValueCase()) {
      case INT_VALUE -> Long.toString(value.getIntValue());
      case BOOL_VALUE -> Boolean.toString(value.getBoolValue());
      case DOUBLE_VALUE -> Double.toString(value.getDoubleValue());
      default -> value.getStringValue();
    };
  }

  static final class CapturingMetricsSender implements OtlpMetricsSender {

    private final List<ExportMetricsServiceRequest> exports = new CopyOnWriteArrayList<>();

    @Override
    public void send(Request request) throws IOException {
      exports.add(ExportMetricsServiceRequest.parseFrom(request.getMetricsData()));
    }

    void reset() {
      exports.clear();
    }

    Optional<ExportMetricsServiceRequest> latest() {
      return exports.isEmpty() ? Optional.empty() : Optional.of(exports.getLast());
    }
  }

  @RestController
  static final class EchoController {

    @GetMapping(PARAMETERIZED_ROUTE)
    String echo(@PathVariable String value) {
      return value;
    }
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class InMemoryExporters {

    @Bean
    CapturingMetricsSender capturingMetricsSender() {
      return new CapturingMetricsSender();
    }

    @Bean
    InMemoryLogRecordExporter inMemoryLogRecordExporter() {
      return InMemoryLogRecordExporter.create();
    }

    @Bean
    EchoController echoController() {
      return new EchoController();
    }
  }
}
