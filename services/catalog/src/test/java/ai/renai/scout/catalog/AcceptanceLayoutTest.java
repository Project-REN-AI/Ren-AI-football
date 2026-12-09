// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClasspathResource;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectPackage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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
  private static final String FIXTURE_PACKAGE = "ai.renai.scout.catalog.layoutfixture";
  private static final Path FIXTURES = Path.of("src/test/resources/acceptance-layout");

  @Test
  void everyAcceptanceSourceAndFeatureIsInTheAcceptancePackage() throws IOException {
    assertThat(filesOutsidePackage(Path.of("acceptance"), AcceptanceTest.ACCEPTANCE_PACKAGE))
        .isEmpty();
  }

  @Test
  void everyAcceptanceScenarioIsTaggedAcceptance() {
    assertThat(scenariosWithoutTheAcceptanceTag(selectPackage(AcceptanceTest.ACCEPTANCE_PACKAGE)))
        .isEmpty();
  }

  @Test
  void rejectsScenarioWithoutTheAcceptanceTag() {
    assertThat(scenariosWithoutTheAcceptanceTag(selectClasspathResource(UNTAGGED_FEATURE)))
        .containsExactly("an untagged scenario");
  }

  @Test
  void rejectsSourcesAndFeaturesOutsideTheAcceptancePackage() throws IOException {
    assertThat(filesOutsidePackage(FIXTURES.resolve("outside"), FIXTURE_PACKAGE))
        .containsExactly(
            FIXTURES.resolve("outside/OutsideSteps.java"),
            FIXTURES.resolve("outside/loose.feature"));
  }

  @Test
  void acceptsSourcesAndFeaturesInSubpackage() throws IOException {
    assertThat(filesOutsidePackage(FIXTURES.resolve("inside"), FIXTURE_PACKAGE)).isEmpty();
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

  private static List<Path> filesOutsidePackage(Path root, String packageName) throws IOException {
    if (!Files.isDirectory(root)) {
      return List.of();
    }
    try (Stream<Path> paths = Files.walk(root)) {
      List<Path> files = paths.filter(Files::isRegularFile).sorted().toList();
      List<Path> outside = new ArrayList<>();
      for (Path file : files) {
        if (!isInPackage(root, file, packageName)) {
          outside.add(file);
        }
      }
      return outside;
    }
  }

  private static boolean isInPackage(Path root, Path file, String packageName) throws IOException {
    String name = file.getFileName().toString();
    if (name.endsWith(".java")) {
      return declaredPackage(file)
          .filter(declared -> isDeclaredIn(declared, packageName))
          .isPresent();
    }
    if (name.endsWith(".feature")) {
      return root.relativize(file).startsWith(Path.of(packageName.replace('.', '/')));
    }
    return true;
  }

  private static Optional<String> declaredPackage(Path source) throws IOException {
    try (Stream<String> lines = Files.lines(source)) {
      return lines
          .map(PACKAGE_DECLARATION::matcher)
          .filter(Matcher::matches)
          .findFirst()
          .map(declaration -> declaration.group(1));
    }
  }

  private static boolean isDeclaredIn(String declared, String packageName) {
    return declared.equals(packageName) || declared.startsWith(packageName + ".");
  }
}
