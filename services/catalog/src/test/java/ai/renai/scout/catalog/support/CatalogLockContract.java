// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.CatalogLock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link CatalogLock} keeps. A concrete subclass runs it against one
 * implementation: {@link #newLock()} returns a free lock that no other test shares, and {@link
 * #eventually} lets the time of that lock pass.
 */
public abstract class CatalogLockContract {

  private static final UUID OWNER = UUID.fromString("01900000-0000-7000-8000-00000000000a");
  private static final UUID OTHER = UUID.fromString("01900000-0000-7000-8000-00000000000b");
  private static final UUID THIRD = UUID.fromString("01900000-0000-7000-8000-00000000000c");

  /** Returns a free lock that no other test shares. */
  protected abstract CatalogLock newLock();

  /**
   * Lets up to {@code duration} pass for the locks, checking {@code condition} as it passes, and
   * returns whether it held at some point, polling with a deadline where the time of the locks
   * cannot be advanced by hand.
   */
  protected abstract boolean eventually(Duration duration, BooleanSupplier condition);

  @Test
  void ownerTakesTheFreeLock() {
    assertThat(newLock().acquire(OWNER)).isTrue();
  }

  @Test
  void noOwnerTakesTheHeldLock() {
    CatalogLock lock = newLock();
    lock.acquire(OWNER);

    assertThat(List.of(lock.acquire(OTHER), lock.acquire(OWNER))).containsExactly(false, false);
  }

  @Test
  void lockExpiresOnceItsTtlPassesWithoutRenewal() {
    CatalogLock lock = newLock();
    lock.acquire(OWNER);

    assertThat(eventually(lock.ttl(), () -> lock.acquire(OTHER))).isTrue();
  }

  @Test
  void renewalByTheOwnerKeepsTheLockPastItsTtl() {
    CatalogLock lock = newLock();
    CatalogLock unrenewed = newLock();
    lock.acquire(OWNER);
    unrenewed.acquire(OWNER);

    boolean unrenewedExpired =
        eventually(lock.ttl(), () -> lock.renew(OWNER) && unrenewed.acquire(OTHER));

    assertThat(List.of(unrenewedExpired, lock.acquire(OTHER))).containsExactly(true, false);
  }

  @Test
  void renewalByAnotherOwnerFailsAndDoesNotExtendTheLock() {
    CatalogLock lock = newLock();
    lock.acquire(OWNER);

    boolean renewed = lock.renew(OTHER);

    assertThat(
            List.of(
                renewed, eventually(lock.ttl(), () -> !lock.renew(OTHER) && lock.acquire(THIRD))))
        .containsExactly(false, true);
  }

  @Test
  void formerOwnerCannotRenewOnceTheLockExpired() {
    CatalogLock lock = newLock();
    lock.acquire(OWNER);
    eventually(lock.ttl(), () -> lock.acquire(OTHER));

    assertThat(List.of(lock.renew(OWNER), lock.acquire(THIRD))).containsExactly(false, false);
  }

  @Test
  void releaseByTheOwnerFreesTheLock() {
    CatalogLock lock = newLock();
    lock.acquire(OWNER);

    lock.release(OWNER);

    assertThat(lock.acquire(OTHER)).isTrue();
  }

  @Test
  void releaseByAnotherOwnerKeepsTheLock() {
    CatalogLock lock = newLock();
    lock.acquire(OWNER);

    lock.release(OTHER);

    assertThat(lock.acquire(THIRD)).isFalse();
  }

  @Test
  void releaseByTheFormerOwnerKeepsTheLockOfTheNewOwner() {
    CatalogLock lock = newLock();
    lock.acquire(OWNER);
    eventually(lock.ttl(), () -> lock.acquire(OTHER));

    lock.release(OWNER);

    assertThat(lock.acquire(THIRD)).isFalse();
  }
}
