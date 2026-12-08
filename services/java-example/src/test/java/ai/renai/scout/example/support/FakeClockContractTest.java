// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.support;

import ai.renai.scout.example.domain.Clock;
import ai.renai.scout.example.domain.ClockContract;
import java.time.Instant;

class FakeClockContractTest extends ClockContract {

  @Override
  protected Clock newClock() {
    return new FakeClock(Instant.parse("2026-12-08T12:00:00Z"));
  }
}
