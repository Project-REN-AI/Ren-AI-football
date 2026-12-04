// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.domain;

/** The name of a {@link Greeting} is blank. */
public final class BlankNameError extends DomainError {

  /** The {@link ProblemCode} of a blank name. */
  public static final ProblemCode CODE = new ProblemCode("example.blank-name");

  private static final long serialVersionUID = 1L;

  /** Creates the error of a blank name. */
  public BlankNameError() {
    super(CODE, "name must not be blank");
  }
}
