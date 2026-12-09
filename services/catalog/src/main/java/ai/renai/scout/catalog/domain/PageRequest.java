// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/** Asks for at most {@code limit} items, skipping the first {@code offset} of the listing. */
public record PageRequest(int offset, int limit) {

  /**
   * Accepts only a non-negative {@code offset} and a positive {@code limit}.
   *
   * @throws IllegalArgumentException if {@code offset} is negative or {@code limit} is not positive
   */
  public PageRequest {
    if (offset < 0) {
      throw new IllegalArgumentException("offset must not be negative, got " + offset);
    }
    if (limit <= 0) {
      throw new IllegalArgumentException("limit must be positive, got " + limit);
    }
  }
}
