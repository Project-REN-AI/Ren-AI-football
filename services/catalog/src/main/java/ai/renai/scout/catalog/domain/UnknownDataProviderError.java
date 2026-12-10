// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/** A purge was asked of a Data Provider that the service does not know. */
public final class UnknownDataProviderError extends DomainError {

  /** The {@link ProblemCode} of a Data Provider the service does not know. */
  public static final ProblemCode CODE = new ProblemCode("catalog.unknown-data-provider");

  private static final long serialVersionUID = 1L;

  /** Creates the error of the unknown {@code dataProvider}. */
  public UnknownDataProviderError(String dataProvider) {
    super(CODE, "The service knows no Data Provider '" + dataProvider + "'; nothing was purged.");
  }
}
