// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import ai.renai.scout.catalog.domain.Page;
import java.util.List;
import java.util.function.Function;

/** Body of a paged listing: {@code { items, offset, limit, total }}. */
public record PageResponse<T>(List<T> items, int offset, int limit, long total) {

  /** The most items a page carries, whatever {@code limit} asks for. */
  public static final int MAX_LIMIT = 200;

  /** Returns the body of {@code page}, with each item turned into its body by {@code item}. */
  public static <S, T> PageResponse<T> of(Page<S> page, Function<S, T> item) {
    return new PageResponse<>(
        page.items().stream().map(item).toList(),
        page.request().offset(),
        page.request().limit(),
        page.total());
  }
}
