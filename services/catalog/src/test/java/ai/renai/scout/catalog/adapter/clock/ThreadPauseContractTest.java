// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.clock;

import ai.renai.scout.catalog.domain.Clock;
import ai.renai.scout.catalog.domain.Pause;
import ai.renai.scout.catalog.domain.PauseContract;

class ThreadPauseContractTest extends PauseContract {

  private final Clock clock = new SystemClock();

  @Override
  protected Pause newPause() {
    return new ThreadPause();
  }

  @Override
  protected Clock clockOfPause() {
    return clock;
  }
}
