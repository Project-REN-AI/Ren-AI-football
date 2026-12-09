// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.Objects;

/**
 * A business rule violation detected by the domain, identified by its {@link ProblemCode}.
 *
 * <p>Carries no HTTP status nor any other transport detail; its message is the English detail of
 * the violation, for developers.
 */
public abstract class DomainError extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final String problemCode;

  /** Creates the error identified by {@code code}, explained by {@code detail}. */
  protected DomainError(ProblemCode code, String detail) {
    super(detail);
    this.problemCode = code.value();
  }

  /** Returns the {@link ProblemCode} that identifies this violation. */
  public ProblemCode code() {
    return new ProblemCode(problemCode);
  }

  /** Returns the English detail of this violation, for developers. */
  public String detail() {
    return Objects.requireNonNull(getMessage());
  }
}
