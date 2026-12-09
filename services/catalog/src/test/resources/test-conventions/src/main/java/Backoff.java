// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
class Backoff {
  void pause() throws InterruptedException {
    Thread.sleep(500);
  }
}
