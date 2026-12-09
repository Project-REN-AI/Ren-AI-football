// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.regex.Pattern;

/**
 * Stable identity of a Problem, {@code <domain>.<kebab-case>}, registered in {@code
 * contracts/problem/codes.yaml}.
 */
public record ProblemCode(String value) {

  private static final Pattern FORMAT = Pattern.compile("[a-z][a-z0-9-]*\\.[a-z][a-z0-9-]*");

  /**
   * Accepts only a {@code value} in the {@code <domain>.<kebab-case>} format.
   *
   * @throws IllegalArgumentException if {@code value} is not in that format
   */
  public ProblemCode {
    if (!FORMAT.matcher(value).matches()) {
      throw new IllegalArgumentException("not a problem code: " + value);
    }
  }

  @Override
  public String toString() {
    return value;
  }
}
