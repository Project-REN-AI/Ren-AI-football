// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Duration;

/**
 * Port to the token bucket that spreads the calls to a Data Provider within its quota, shared by
 * every replica that calls it with the same key. The bucket starts full and refills continuously,
 * up to its capacity.
 */
public interface TokenBucket {

  /**
   * Takes a token and returns {@link Duration#ZERO}, or, when the bucket has none, takes nothing
   * and returns how long until the next token.
   *
   * @throws DataProviderFailure if the bucket cannot be read
   */
  Duration take();

  /**
   * Empties the bucket so that its next token comes only after {@code retryAfter}, as a Data
   * Provider that rejected a call over its quota asks; a bucket already emptier keeps its tokens.
   *
   * @throws DataProviderFailure if the bucket cannot be written
   */
  void drainFor(Duration retryAfter);
}
