// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * The {@link CatalogLock} as one owner holds it: renewed once a third of its TTL has passed since
 * it was taken or last renewed, and lost for good once a renewal fails, so that the owner stops
 * changing the catalog.
 */
public final class HeldCatalogLock {

  // See ADR-0023
  private static final int RENEWALS_PER_TTL = 3;

  private final CatalogLock lock;
  private final UUID owner;
  private final Clock clock;
  private final Duration renewEvery;
  private Instant renewedAt;
  private boolean renewalFailed;

  private HeldCatalogLock(CatalogLock lock, UUID owner, Clock clock, Instant takenAt) {
    this.lock = lock;
    this.owner = owner;
    this.clock = clock;
    this.renewEvery = lock.ttl().dividedBy(RENEWALS_PER_TTL);
    this.renewedAt = takenAt;
  }

  /**
   * Takes {@code lock} for {@code owner} and returns it held, or returns empty while another owner
   * holds it.
   */
  public static Optional<HeldCatalogLock> take(CatalogLock lock, UUID owner, Clock clock) {
    Instant takenAt = clock.now();
    if (!lock.acquire(owner)) {
      return Optional.empty();
    }
    return Optional.of(new HeldCatalogLock(lock, owner, clock, takenAt));
  }

  /**
   * Renews the lock when the clock tells that a third of its TTL has passed since it was taken or
   * last renewed; does nothing before that or once the lock is lost. A renewal that the lock
   * refuses, or that fails, loses the lock; the failure is then thrown.
   */
  public synchronized void renewIfDue() {
    Instant now = clock.now();
    if (renewalFailed || now.isBefore(renewedAt.plus(renewEvery))) {
      return;
    }
    boolean renewed = false;
    try {
      renewed = lock.renew(owner);
    } finally {
      renewalFailed = !renewed;
      renewedAt = now;
    }
  }

  /** Returns whether a renewal failed, so that the owner may no longer hold the lock. */
  public synchronized boolean lost() {
    return renewalFailed;
  }

  /** Frees the lock when the owner still holds it; leaves the lock of any other owner. */
  public void release() {
    lock.release(owner);
  }
}
