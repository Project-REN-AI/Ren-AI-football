// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.management;

import ai.renai.scout.catalog.adapter.http.AccessLogFilter;
import ai.renai.scout.catalog.adapter.sync.CatalogSyncLauncher;
import ai.renai.scout.catalog.domain.CatalogSyncRunner;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.boot.actuate.autoconfigure.web.ManagementContextConfiguration;
import org.springframework.boot.actuate.autoconfigure.web.ManagementContextType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.web.filter.ServerHttpObservationFilter;

/**
 * Puts the {@link CatalogSyncController} in the child context of the management port: the Catalog
 * Sync is served there and never on the public port, with a server span and an access log line per
 * request, as the public routes have. Registered in {@code
 * META-INF/spring/...ManagementContextConfiguration.imports}, never component scanned.
 */
@ManagementContextConfiguration(value = ManagementContextType.CHILD, proxyBeanMethods = false)
@ConditionalOnBean(CatalogSyncRunner.class)
public class CatalogSyncManagementConfiguration {

  private static final String[] SYNC_PATHS = {"/sync", "/sync/*"};

  @Bean
  FilterRegistrationBean<ServerHttpObservationFilter> catalogSyncObservationFilter(
      ObservationRegistry observations) {
    FilterRegistrationBean<ServerHttpObservationFilter> registration =
        new FilterRegistrationBean<>(new ServerHttpObservationFilter(observations));
    registration.addUrlPatterns(SYNC_PATHS);
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
    return registration;
  }

  @Bean
  FilterRegistrationBean<AccessLogFilter> catalogSyncAccessLogFilter() {
    FilterRegistrationBean<AccessLogFilter> registration =
        new FilterRegistrationBean<>(new AccessLogFilter());
    registration.addUrlPatterns(SYNC_PATHS);
    return registration;
  }

  @Bean
  CatalogSyncController catalogSyncController(
      CatalogSyncRunner runner, CatalogSyncLauncher launcher) {
    return new CatalogSyncController(runner, launcher);
  }
}
