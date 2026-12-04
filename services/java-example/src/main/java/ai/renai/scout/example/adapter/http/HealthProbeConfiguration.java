// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.adapter.http;

import io.micrometer.observation.ObservationPredicate;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.ServerRequestObservationContext;

@Configuration(proxyBeanMethods = false)
class HealthProbeConfiguration {

  private static final Set<String> PATHS = Set.of("/livez", "/readyz");

  static boolean isProbe(HttpServletRequest request) {
    return PATHS.contains(request.getServletPath());
  }

  @Bean
  ObservationPredicate healthProbesAreNotObserved() {
    return (name, context) ->
        !(context instanceof ServerRequestObservationContext server
            && server.getCarrier() != null
            && isProbe(server.getCarrier()));
  }
}
