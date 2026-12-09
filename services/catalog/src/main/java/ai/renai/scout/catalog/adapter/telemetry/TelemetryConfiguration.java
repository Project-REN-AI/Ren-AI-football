// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.telemetry;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.OpenTelemetryServerRequestObservationConvention;

@Configuration(proxyBeanMethods = false)
class TelemetryConfiguration {

  @Bean
  InitializingBean installOpenTelemetryLogbackAppender(OpenTelemetry openTelemetry) {
    return () -> OpenTelemetryAppender.install(openTelemetry);
  }

  @Bean
  OpenTelemetryServerRequestObservationConvention
      openTelemetryServerRequestObservationConvention() {
    return new OpenTelemetryServerRequestObservationConvention();
  }
}
