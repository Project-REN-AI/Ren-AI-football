// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The {@code football-data.quota.*} configuration: the calls a minute that the plan of the key
 * allows, summed over every replica, and how long a call waits for a token of that quota before the
 * competition it reads fails with {@code quota-wait-exceeded}. See ADR-0022.
 */
@ConfigurationProperties("football-data.quota")
public record FootballDataQuotaProperties(
    @DefaultValue("10") int perMinute, @DefaultValue("PT2M") Duration maxWait) {

  private static final Duration MINUTE = Duration.ofMinutes(1);

  /**
   * Accepts a positive quota and a maximum wait longer than a minute, the time the bucket takes to
   * refill.
   *
   * @throws IllegalArgumentException if {@code perMinute} is not positive or {@code maxWait} is a
   *     minute or less
   */
  public FootballDataQuotaProperties {
    if (perMinute <= 0) {
      throw new IllegalArgumentException("the quota must be positive, not " + perMinute);
    }
    if (maxWait.compareTo(MINUTE) <= 0) {
      throw new IllegalArgumentException(
          "the quota wait must be longer than a minute, not " + maxWait);
    }
  }
}
