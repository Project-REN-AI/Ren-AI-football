// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;

/**
 * The public API of the catalog as {@code contracts/catalog/openapi.yaml} describes it, which
 * judges the responses of the service.
 */
public final class CatalogApiContract {

  private static final OpenApiContract CONTRACT =
      new OpenApiContract(Path.of("..", "..", "contracts", "catalog", "openapi.yaml"));

  private CatalogApiContract() {}

  /**
   * Returns why {@code response} to {@code method} on the path {@code template}, such as {@code
   * /competitions/{id}}, breaks the contract: an undocumented status or media type, or a body that
   * its schema rejects. Empty when the response keeps the contract.
   */
  public static List<String> violations(
      String method, String template, HttpResponse<String> response) {
    return violations(
        method,
        template,
        response.statusCode(),
        response.headers().firstValue("Content-Type").orElse(""),
        response.body());
  }

  /**
   * Returns why a response with {@code status}, {@code mediaType} and {@code body} to {@code
   * method} on the path {@code template} breaks the contract; empty when it keeps it.
   */
  public static List<String> violations(
      String method, String template, int status, String mediaType, String body) {
    return CONTRACT.violations(method, template, status, mediaType, body);
  }
}
