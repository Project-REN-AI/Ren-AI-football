// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.List;

/**
 * The {@code items} of a listing that a {@link PageRequest} with {@code offset} and {@code limit}
 * asked for, out of the {@code total} items of the whole listing.
 */
public record Page<T>(List<T> items, int offset, int limit, long total) {

  /** Copies {@code items}, so the page never changes after it is made. */
  public Page {
    items = List.copyOf(items);
  }
}
