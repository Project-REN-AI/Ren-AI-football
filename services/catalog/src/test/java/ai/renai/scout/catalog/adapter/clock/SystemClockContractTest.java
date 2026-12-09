// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.clock;

import ai.renai.scout.catalog.domain.Clock;
import ai.renai.scout.catalog.domain.ClockContract;

class SystemClockContractTest extends ClockContract {

  @Override
  protected Clock newClock() {
    return new SystemClock();
  }
}
