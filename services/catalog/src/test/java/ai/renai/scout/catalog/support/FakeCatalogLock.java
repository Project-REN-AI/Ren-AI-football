// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.CatalogLock;
import ai.renai.scout.catalog.domain.CatalogLockFailure;
import ai.renai.scout.catalog.domain.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * In-memory {@link CatalogLock} on the time of a {@link Clock}, with the TTL of 60 seconds the
 * service gives the lock in Redis. The test can break it, so that every use fails as a lock that
 * cannot be reached does.
 */
public final class FakeCatalogLock implements CatalogLock {

  private static final Duration LOCK_TTL = Duration.ofSeconds(60);

  private final Clock clock;
  private @Nullable UUID holder;
  private Instant expiresAt = Instant.MIN;
  private boolean broken;

  /** Creates a free lock on {@code clock}. */
  public FakeCatalogLock(Clock clock) {
    this.clock = clock;
  }

  @Override
  public synchronized boolean acquire(UUID owner) {
    reachable();
    if (heldBy() != null) {
      return false;
    }
    holder = owner;
    expiresAt = clock.now().plus(LOCK_TTL);
    return true;
  }

  @Override
  public synchronized boolean renew(UUID owner) {
    reachable();
    if (!owner.equals(heldBy())) {
      return false;
    }
    expiresAt = clock.now().plus(LOCK_TTL);
    return true;
  }

  @Override
  public synchronized void release(UUID owner) {
    reachable();
    if (owner.equals(heldBy())) {
      expiresAt = Instant.MIN;
    }
  }

  @Override
  public Duration ttl() {
    return LOCK_TTL;
  }

  /** Returns whether any owner holds the lock now. */
  public synchronized boolean held() {
    return heldBy() != null;
  }

  /** Makes every later use of the lock fail with a {@link CatalogLockFailure}. */
  public synchronized void breakDown() {
    broken = true;
  }

  /** Frees the lock and repairs it, as a new lock. */
  public synchronized void clear() {
    expiresAt = Instant.MIN;
    broken = false;
  }

  private @Nullable UUID heldBy() {
    return clock.now().isBefore(expiresAt) ? holder : null;
  }

  private void reachable() {
    if (broken) {
      throw new CatalogLockFailure(
          "the test broke the lock", new IllegalStateException("the lock is broken"));
    }
  }
}
