// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Duration;

/** Port through which the domain waits; it never waits otherwise. */
@FunctionalInterface
public interface Pause {

  /**
   * Returns once at least {@code duration} has passed on the {@link Clock}.
   *
   * @throws InterruptedException if the thread is interrupted before or while it waits, clearing
   *     its interrupt flag
   */
  void pause(Duration duration) throws InterruptedException;
}
