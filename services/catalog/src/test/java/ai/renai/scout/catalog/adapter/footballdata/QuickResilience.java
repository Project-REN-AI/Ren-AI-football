// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import java.time.Duration;

final class QuickResilience {

  static final int MAX_ATTEMPTS = 4;
  static final int CIRCUIT_WINDOW = 2 * MAX_ATTEMPTS;
  static final Duration OPEN_FOR = Duration.ofMillis(500);

  private QuickResilience() {}

  static FootballDataResilienceProperties properties() {
    return new FootballDataResilienceProperties(
        new FootballDataResilienceProperties.Retry(MAX_ATTEMPTS, Duration.ofMillis(10), 2, 0.5),
        new FootballDataResilienceProperties.Circuit(
            50, CIRCUIT_WINDOW, CIRCUIT_WINDOW, OPEN_FOR, 1));
  }
}
