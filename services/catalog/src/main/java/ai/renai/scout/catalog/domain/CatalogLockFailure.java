// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/** The {@link CatalogLock} could not be reached, so whether an owner holds it is unknown. */
public final class CatalogLockFailure extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /** Creates the failure explained by {@code detail}, caused by {@code cause}. */
  public CatalogLockFailure(String detail, Throwable cause) {
    super(detail, cause);
  }
}
