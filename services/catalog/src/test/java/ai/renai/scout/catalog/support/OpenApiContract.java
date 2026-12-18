// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * An OpenAPI document of {@code contracts/}, or a JSON Schema next to it, that judges the bodies of
 * responses and messages, resolving the references between the files of {@code contracts/}.
 */
public final class OpenApiContract {

  private static final SchemaRegistry SCHEMAS =
      SchemaRegistry.withDefaultDialect(
          SpecificationVersion.DRAFT_2020_12,
          registry -> registry.schemas(OpenApiContract::readContractFile));

  private final URI uri;
  private final JsonNode document;

  /** Reads the OpenAPI document at {@code path}. */
  public OpenApiContract(Path path) {
    this.uri = path.toAbsolutePath().normalize().toUri();
    this.document = new YAMLMapper().readTree(read(path));
  }

  /**
   * Returns why a response with {@code status}, {@code mediaType} and {@code body} to {@code
   * method} on the path {@code template}, such as {@code /competitions/{id}}, breaks the document:
   * an undocumented status or media type, or a body that its schema rejects. Empty when the
   * response keeps it.
   */
  public List<String> violations(
      String method, String template, int status, String mediaType, String body) {
    String operation = method + " " + template;
    String pointer =
        "/paths/"
            + escape(template)
            + "/"
            + method.toLowerCase(Locale.ROOT)
            + "/responses/"
            + status;
    JsonNode documented = document.at(pointer);
    if (documented.isMissingNode()) {
      return List.of(operation + " does not document status " + status);
    }
    if (documented.has("$ref")) {
      pointer = documented.get("$ref").asString().substring(1);
    }
    String schema = pointer + "/content/" + escape(mediaType) + "/schema";
    if (document.at(schema).isMissingNode()) {
      return List.of(operation + " does not document " + mediaType + " for status " + status);
    }
    return validate(SchemaLocation.of(uri + "#" + encode(schema)), body);
  }

  /**
   * Returns why the JSON Schema at {@code schema} rejects {@code body}; empty when it accepts it.
   */
  public static List<String> schemaViolations(Path schema, String body) {
    return validate(
        SchemaLocation.of(schema.toAbsolutePath().normalize().toUri().toString()), body);
  }

  private static List<String> validate(SchemaLocation location, String body) {
    return SCHEMAS.getSchema(location).validate(body, InputFormat.JSON).stream()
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

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
