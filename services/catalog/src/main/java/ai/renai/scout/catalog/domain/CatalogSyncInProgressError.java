// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/** A Catalog Sync was asked while another holds the lock of the catalog, in any replica. */
public final class CatalogSyncInProgressError extends DomainError {

  /** The {@link ProblemCode} of a sync asked while another runs. */
  public static final ProblemCode CODE = new ProblemCode("catalog.sync-in-progress");

  private static final long serialVersionUID = 1L;

  /** Creates the error of a sync asked while another runs. */
  public CatalogSyncInProgressError() {
    super(CODE, "Another Catalog Sync is running; this one did not start.");
  }
}
