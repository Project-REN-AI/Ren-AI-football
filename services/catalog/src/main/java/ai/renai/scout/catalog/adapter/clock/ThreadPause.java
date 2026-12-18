// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.clock;

import ai.renai.scout.catalog.domain.Pause;
import java.time.Duration;

/** {@link Pause} that puts the calling thread to sleep. */
public final class ThreadPause implements Pause {

  @Override
  public void pause(Duration duration) throws InterruptedException {
    Thread.sleep(duration);
  }
}
