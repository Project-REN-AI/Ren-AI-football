// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.adapter.clock;

import ai.renai.scout.example.domain.Clock;
import ai.renai.scout.example.domain.ClockContract;

class SystemClockContractTest extends ClockContract {

  @Override
  protected Clock newClock() {
    return new SystemClock();
  }
}
