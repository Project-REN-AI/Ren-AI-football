// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.regex.Pattern;

/**
 * A Data Provider could not describe one Competition. Its kebab-case {@code failure} code, such as
 * {@code missing-credentials}, is what the Catalog Sync records as the outcome of that Competition.
 */
public final class DataProviderFailure extends RuntimeException {

  private static final long serialVersionUID = 1L;
  private static final Pattern KEBAB_CASE = Pattern.compile("[a-z][a-z0-9]*(-[a-z0-9]+)*");

  private final String failureCode;

  /**
   * Creates the failure identified by {@code failure} and explained by {@code detail}.
   *
   * @throws IllegalArgumentException if {@code failure} is not kebab-case
   */
  public DataProviderFailure(String failure, String detail) {
    super(detail);
    this.failureCode = kebabCase(failure);
  }

  /**
   * Creates the failure identified by {@code failure} and explained by {@code detail}, caused by
   * {@code cause}.
   *
   * @throws IllegalArgumentException if {@code failure} is not kebab-case
   */
  public DataProviderFailure(String failure, String detail, Throwable cause) {
    super(detail, cause);
    this.failureCode = kebabCase(failure);
  }

  private static String kebabCase(String failure) {
    if (!KEBAB_CASE.matcher(failure).matches()) {
      throw new IllegalArgumentException("not a kebab-case failure code: " + failure);
    }
    return failure;
  }

  /** Returns the kebab-case code of this failure. */
  public String failure() {
    return failureCode;
  }
}
