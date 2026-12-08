// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ComposeFileTest {

  private static final String COMPOSE =
      """
      services:
        postgres:
          image: postgres:18-alpine@sha256:0000000000000000000000000000000000000000000000000000000000000000
          profiles: [examples]
        java-example:
          build:
            context: .
        placeholder:
      """;

  @TempDir Path directory;

  private Path composeFile;

  @BeforeEach
  void writeComposeFile() throws IOException {
    composeFile = Files.writeString(directory.resolve("compose.yaml"), COMPOSE);
  }

  @Test
  void returnsTheImageOfTheNamedService() {
    assertThat(new ComposeFile(composeFile).image("postgres"))
        .isEqualTo(
            "postgres:18-alpine@sha256:0000000000000000000000000000000000000000000000000000000000000000");
  }

  @ParameterizedTest
  @ValueSource(strings = {"redis", "java-example", "placeholder"})
  void rejectsServiceWithoutImage(String service) {
    assertThatThrownBy(() -> new ComposeFile(composeFile).image(service))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("service " + service + " has no image in " + composeFile);
  }

  @Test
  void readsTheRootComposeFile() {
    assertThat(ComposeFile.root().image("postgres")).startsWith("postgres:").contains("@sha256:");
  }
}
