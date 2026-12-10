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
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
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

@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "management.otlp.metrics.export.step=100ms")
@Import({
  FakeCatalogCache.class,
  FakeCatalogStore.class,
  FakeCatalogSyncStore.class,
  FakeClock.class,
  FakeIdGenerator.class
})
@Isolated
@Execution(ExecutionMode.SAME_THREAD)
class OtlpExportWithoutEndpointTest {

  @Autowired private FakeCatalogCache cache;
  @LocalServerPort private int port;
  @Autowired private CountingMetricsSender metrics;

  @BeforeEach
  void forgetCachedReads() {
    cache.clear();
  }

  @Test
  void noMetricIsExportedWithoutAnOtlpEndpoint() throws IOException, InterruptedException {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/competitions?limit=10"))
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      client.send(request, HttpResponse.BodyHandlers.discarding());
    }

    await()
        .during(Duration.ofSeconds(1))
        .atMost(Duration.ofSeconds(2))
        .untilAsserted(() -> assertThat(metrics.exports).hasValue(0));
  }

  static final class CountingMetricsSender implements OtlpMetricsSender {

    private final AtomicInteger exports = new AtomicInteger();

    @Override
    public void send(Request request) {
      exports.incrementAndGet();
    }
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class CountingExporter {

    @Bean
    CountingMetricsSender countingMetricsSender() {
      return new CountingMetricsSender();
    }
  }
}
