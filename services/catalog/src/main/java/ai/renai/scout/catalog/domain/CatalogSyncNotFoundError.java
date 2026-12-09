// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;

/** No {@link CatalogSync} has the id asked for, or none has run yet. */
public final class CatalogSyncNotFoundError extends DomainError {

  /** The {@link ProblemCode} of a sync that does not exist. */
  public static final ProblemCode CODE = new ProblemCode("catalog.sync-not-found");

  private static final long serialVersionUID = 1L;

  private CatalogSyncNotFoundError(String detail) {
    super(CODE, detail);
  }

  /** Returns the error of the missing sync {@code id}. */
  public static CatalogSyncNotFoundError withId(UUID id) {
    return new CatalogSyncNotFoundError("No catalog sync has the id " + id + ".");
  }

  /** Returns the error of asking for the latest sync before any has run. */
  public static CatalogSyncNotFoundError noneYet() {
    return new CatalogSyncNotFoundError("No catalog sync has run yet.");
  }
}
