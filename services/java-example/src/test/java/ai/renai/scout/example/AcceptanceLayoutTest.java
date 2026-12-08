// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClasspathResource;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectPackage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.platform.engine.DiscoverySelector;
import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.engine.TestTag;
import org.junit.platform.testkit.engine.EngineTestKit;

@Tag("architecture")
class AcceptanceLayoutTest {

  private static final Pattern PACKAGE_DECLARATION =
      Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;.*$");
  private static final TestTag ACCEPTANCE_TAG = TestTag.create("acceptance");
  private static final String UNTAGGED_FEATURE = "acceptance-layout/untagged.feature";
  private static final Path FIXTURES = Path.of("src/test/resources/acceptance-layout");

  @Test
  void everyAcceptanceSourceDeclaresTheAcceptancePackage() throws IOException {
    assertThat(sourcesOutsideTheAcceptancePackage(Path.of("acceptance"))).isEmpty();
  }

  @Test
  void everyAcceptanceScenarioIsTaggedAcceptance() {
    assertThat(scenariosWithoutTheAcceptanceTag(selectPackage(AcceptanceTest.ACCEPTANCE_PACKAGE)))
        .isEmpty();
  }

  @Test
  void rejectsAScenarioWithoutTheAcceptanceTag() {
    assertThat(scenariosWithoutTheAcceptanceTag(selectClasspathResource(UNTAGGED_FEATURE)))
        .containsExactly("an untagged scenario");
  }

  @Test
  void rejectsAnAcceptanceSourceDeclaredOutsideTheAcceptancePackage() throws IOException {
    assertThat(sourcesOutsideTheAcceptancePackage(FIXTURES.resolve("outside")))
        .containsExactly(FIXTURES.resolve("outside/OutsideSteps.java"));
  }

  @Test
  void acceptsAnAcceptanceSourceDeclaredInSubpackage() throws IOException {
    assertThat(sourcesOutsideTheAcceptancePackage(FIXTURES.resolve("inside"))).isEmpty();
  }

  private static List<String> scenariosWithoutTheAcceptanceTag(DiscoverySelector selector) {
    TestDescriptor engine =
        EngineTestKit.engine("cucumber").selectors(selector).discover().getEngineDescriptor();
    return engine.getDescendants().stream()
        .filter(TestDescriptor::isTest)
        .filter(scenario -> !scenario.getTags().contains(ACCEPTANCE_TAG))
        .map(TestDescriptor::getDisplayName)
        .sorted()
        .toList();
  }

  private static List<Path> sourcesOutsideTheAcceptancePackage(Path root) throws IOException {
    if (!Files.isDirectory(root)) {
      return List.of();
    }
    try (Stream<Path> paths = Files.walk(root)) {
      List<Path> sources =
          paths.filter(path -> path.toString().endsWith(".java")).sorted().toList();
      List<Path> outside = new ArrayList<>();
      for (Path source : sources) {
        if (!declaresTheAcceptancePackage(source)) {
          outside.add(source);
        }
      }
      return outside;
    }
  }

  private static boolean declaresTheAcceptancePackage(Path source) throws IOException {
    try (Stream<String> lines = Files.lines(source)) {
      return lines
          .map(PACKAGE_DECLARATION::matcher)
          .filter(Matcher::matches)
          .findFirst()
          .map(declaration -> declaration.group(1))
          .filter(AcceptanceTest::isInTheAcceptancePackage)
          .isPresent();
    }
  }
}
