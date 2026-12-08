// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.adapter.clock;

import ai.renai.scout.example.domain.Clock;
import java.time.Instant;

/** {@link Clock} that reads the platform wall clock. */
public final class SystemClock implements Clock {

  @Override
  public Instant now() {
    return Instant.now();
  }
}
