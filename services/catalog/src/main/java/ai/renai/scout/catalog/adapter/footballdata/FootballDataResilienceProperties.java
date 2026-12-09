// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The {@code football-data.resilience.*} configuration: how the football-data.org Data Provider
 * retries a call that times out or that it answers with {@code 5xx} or {@code 429}, and when its
 * circuit opens. See ADR-0024.
 */
@ConfigurationProperties("football-data.resilience")
public record FootballDataResilienceProperties(
    @DefaultValue Retry retry, @DefaultValue Circuit circuit) {

  /**
   * Up to {@code maxAttempts} attempts of each call, the first wait between them {@code
   * initialBackoff}, each next one {@code multiplier} times longer, all of them spread by a random
   * {@code jitter}, a fraction of the wait.
   */
  public record Retry(
      @DefaultValue("4") int maxAttempts,
      @DefaultValue("PT1S") Duration initialBackoff,
      @DefaultValue("2") double multiplier,
      @DefaultValue("0.5") double jitter) {

    /**
     * Accepts at least one attempt, a positive first wait, a multiplier of at least one and a
     * jitter from zero up to one.
     *
     * @throws IllegalArgumentException if any of them is outside its range
     */
    public Retry {
      require(maxAttempts >= 1, "at least one attempt, not " + maxAttempts);
      require(initialBackoff.isPositive(), "a positive initial backoff, not " + initialBackoff);
      require(multiplier >= 1, "a multiplier of at least one, not " + multiplier);
      require(jitter >= 0 && jitter < 1, "a jitter from zero up to one, not " + jitter);
    }
  }

  /**
   * The circuit opens once at least {@code minimumCalls} of the last {@code window} calls were made
   * and {@code failureRate} percent of them failed, refuses every call for {@code openFor}, then
   * lets {@code halfOpenCalls} calls through to decide whether it closes or opens again.
   */
  public record Circuit(
      @DefaultValue("50") float failureRate,
      @DefaultValue("10") int window,
      @DefaultValue("5") int minimumCalls,
      @DefaultValue("PT5M") Duration openFor,
      @DefaultValue("1") int halfOpenCalls) {

    /**
     * Accepts a failure rate above zero up to a hundred, a positive window of at least the minimum
     * calls, which are positive, a positive time open and at least one call while half open.
     *
     * @throws IllegalArgumentException if any of them is outside its range
     */
    public Circuit {
      require(
          failureRate > 0 && failureRate <= 100, "a failure rate in (0, 100], not " + failureRate);
      require(
          minimumCalls >= 1 && minimumCalls <= window,
          "minimum calls from one up to the window " + window + ", not " + minimumCalls);
      require(openFor.isPositive(), "a positive time open, not " + openFor);
      require(halfOpenCalls >= 1, "at least one call while half open, not " + halfOpenCalls);
    }
  }

  private static void require(boolean valid, String expected) {
    if (!valid) {
      throw new IllegalArgumentException("the resilience of football-data.org needs " + expected);
    }
  }
}
