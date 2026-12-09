// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Duration;
import java.util.UUID;

/**
 * Port to the one lock of the whole catalog, shared by every replica, that lets a single owner at a
 * time change the catalog, such as a {@link CatalogSync}. An owner is the token it took the lock
 * with, a UUID that no other owner has. The lock expires once {@link #ttl()} passes without a
 * renewal by its owner. Each use throws {@link CatalogLockFailure} when the lock cannot be reached.
 */
public interface CatalogLock {

  /**
   * Takes the lock for {@code owner} for one {@link #ttl()} and returns {@code true}, or, while any
   * owner holds it, takes nothing and returns {@code false}.
   */
  boolean acquire(UUID owner);

  /**
   * Extends the lock of {@code owner} to one {@link #ttl()} from now and returns {@code true}, or,
   * when {@code owner} no longer holds it, changes nothing and returns {@code false}.
   */
  boolean renew(UUID owner);

  /** Frees the lock when {@code owner} holds it; leaves the lock of any other owner as it is. */
  void release(UUID owner);

  /** Returns how long the lock lasts without a renewal. */
  Duration ttl();
}
