// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.Clock;
import ai.renai.scout.catalog.domain.Pause;
import ai.renai.scout.catalog.domain.PauseContract;

class FakePauseContractTest extends PauseContract {

  private final FakeClock clock = new FakeClock();

  @Override
  protected Pause newPause() {
    return new FakePause(clock);
  }

  @Override
  protected Clock clockOfPause() {
    return clock;
  }
}
