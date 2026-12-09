// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * The public API of the catalog as {@code contracts/catalog/openapi.yaml} describes it, which
 * judges the responses of the service.
 */
public final class CatalogApiContract {

  private static final Path OPENAPI = Path.of("..", "..", "contracts", "catalog", "openapi.yaml");
  private static final URI OPENAPI_URI = OPENAPI.toAbsolutePath().normalize().toUri();
  private static final JsonNode DOCUMENT = read();
  private static final SchemaRegistry SCHEMAS =
      SchemaRegistry.withDefaultDialect(
          SpecificationVersion.DRAFT_2020_12,
          registry -> registry.schemas(CatalogApiContract::readContractFile));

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
    String operation = method + " " + template;
    String pointer =
        "/paths/"
            + escape(template)
            + "/"
            + method.toLowerCase(Locale.ROOT)
            + "/responses/"
            + status;
    JsonNode documented = DOCUMENT.at(pointer);
    if (documented.isMissingNode()) {
      return List.of(operation + " does not document status " + status);
    }
    if (documented.has("$ref")) {
      pointer = documented.get("$ref").asString().substring(1);
    }
    String schema = pointer + "/content/" + escape(mediaType) + "/schema";
    if (DOCUMENT.at(schema).isMissingNode()) {
      return List.of(operation + " does not document " + mediaType + " for status " + status);
    }
    return SCHEMAS
        .getSchema(SchemaLocation.of(OPENAPI_URI + "#" + encode(schema)))
        .validate(body, InputFormat.JSON)
        .stream()
        .map(Object::toString)
        .toList();
  }

  private static String escape(String token) {
    return token.replace("~", "~0").replace("/", "~1");
  }

  private static String encode(String pointer) {
    return pointer.replace("{", "%7B").replace("}", "%7D");
  }

  private static @Nullable String readContractFile(String iri) {
    URI uri = URI.create(iri);
    return "file".equals(uri.getScheme()) ? read(Path.of(uri)) : null;
  }

  private static JsonNode read() {
    return new YAMLMapper().readTree(read(OPENAPI));
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
