// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.management;

import ai.renai.scout.catalog.adapter.http.AccessLogFilter;
import ai.renai.scout.catalog.domain.MatchLinkManagement;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.boot.actuate.autoconfigure.web.ManagementContextConfiguration;
import org.springframework.boot.actuate.autoconfigure.web.ManagementContextType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.web.filter.ServerHttpObservationFilter;

/**
 * Puts the {@link MatchLinkController} and the {@link MatchReferencesController} in the child
 * context of the management port: the Match Links and the ids a Data Provider gives a match are
 * served there and never on the public port, with a server span and an access log line per request,
 * as the public routes have. Registered in {@code
 * META-INF/spring/...ManagementContextConfiguration.imports}, never component scanned.
 */
@ManagementContextConfiguration(value = ManagementContextType.CHILD, proxyBeanMethods = false)
@ConditionalOnBean(MatchLinkManagement.class)
public class MatchLinkManagementConfiguration {

  private static final String[] MANAGEMENT_PATHS = {"/match-links", "/match-links/*", "/matches/*"};

  @Bean
  FilterRegistrationBean<ServerHttpObservationFilter> matchLinkObservationFilter(
      ObservationRegistry observations) {
    FilterRegistrationBean<ServerHttpObservationFilter> registration =
        new FilterRegistrationBean<>(new ServerHttpObservationFilter(observations));
    registration.addUrlPatterns(MANAGEMENT_PATHS);
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
    return registration;
  }

  @Bean
  FilterRegistrationBean<AccessLogFilter> matchLinkAccessLogFilter() {
    FilterRegistrationBean<AccessLogFilter> registration =
        new FilterRegistrationBean<>(new AccessLogFilter());
    registration.addUrlPatterns(MANAGEMENT_PATHS);
    return registration;
  }

  @Bean
  MatchLinkController matchLinkController(MatchLinkManagement management) {
    return new MatchLinkController(management);
  }

  @Bean
  MatchReferencesController matchReferencesController(MatchLinkManagement management) {
    return new MatchReferencesController(management);
  }
}
