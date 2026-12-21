// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/**
 * The {@link CatalogStore} gave up the changes of {@link CatalogStore#atomically} because they
 * conflicted with changes running at the same time, such as two writers that wait on each other;
 * none of them was kept, and running them again may succeed.
 */
public final class CatalogWriteConflict extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /** Creates the conflict explained by {@code detail}, caused by {@code cause}. */
  public CatalogWriteConflict(String detail, Throwable cause) {
    super(detail, cause);
  }
}
