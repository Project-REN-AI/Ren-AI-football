// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import java.time.Duration;

@FunctionalInterface
interface Pause {

  void pause(Duration duration) throws InterruptedException;
}
