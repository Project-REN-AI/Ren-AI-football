// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.telemetry;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertyResolver;
import org.springframework.core.env.PropertySource;
import org.springframework.util.StringUtils;

class OtlpMetricsExportEnvironmentPostProcessor implements EnvironmentPostProcessor {

  private static final String ENABLED = "management.otlp.metrics.export.enabled";
  private static final String URL = "management.otlp.metrics.export.url";

  @Override
  public void postProcessEnvironment(
      ConfigurableEnvironment environment, SpringApplication application) {
    environment.getPropertySources().addLast(new DisabledWithoutUrl(environment));
  }

  private static final class DisabledWithoutUrl extends PropertySource<Object> {

    private final PropertyResolver environment;

    DisabledWithoutUrl(PropertyResolver environment) {
      super("otlpMetricsExportDisabledWithoutUrl");
      this.environment = environment;
    }

    @Override
    public @Nullable Object getProperty(String name) {
      if (ENABLED.equals(name) && !StringUtils.hasText(environment.getProperty(URL))) {
        return "false";
      }
      return null;
    }
  }
}
