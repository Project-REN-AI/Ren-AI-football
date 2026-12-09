// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import java.beans.PropertyEditorSupport;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.web.bind.WebDataBinder;

/**
 * Binds a request parameter to a {@link UUID} only when it is in the canonical lowercase form that
 * {@code contracts/catalog/openapi.yaml} declares, so that the lenient {@link UUID#fromString}
 * never turns text such as {@code 1-2-3-4-5} into an id. Any other text is a parameter of the wrong
 * type.
 */
public final class CanonicalUuidEditor extends PropertyEditorSupport {

  private static final Pattern CANONICAL =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

  /** Makes {@code binder} bind every {@link UUID} parameter with this editor. */
  public static void registerOn(WebDataBinder binder) {
    binder.registerCustomEditor(UUID.class, new CanonicalUuidEditor());
  }

  @Override
  public void setAsText(String text) {
    if (!CANONICAL.matcher(text).matches()) {
      throw new IllegalArgumentException("not a canonical lowercase UUID");
    }
    setValue(UUID.fromString(text));
  }
}
