// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/** A Docker Compose file read for the images its services declare. */
public record ComposeFile(Path path) {

  private static final Path ROOT = Path.of("..", "..", "compose.yaml");

  /** Returns the {@code compose.yaml} at the monorepo root. */
  public static ComposeFile root() {
    return new ComposeFile(ROOT);
  }

  /**
   * Returns the {@code image} that {@code service} declares, digest included.
   *
   * @throws IllegalArgumentException if the file has no such service or the service declares no
   *     image
   */
  public String image(String service) {
    JsonNode image = read().path("services").path(service).path("image");
    if (!image.isString()) {
      throw new IllegalArgumentException("service " + service + " has no image in " + path);
    }
    return image.stringValue();
  }

  private JsonNode read() {
    try {
      return new YAMLMapper().readTree(Files.readString(path));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
