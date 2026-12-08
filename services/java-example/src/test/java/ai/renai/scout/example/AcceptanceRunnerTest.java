// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClasspathResource;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.engine.TestTag;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Event;

class AcceptanceRunnerTest {

  private static final String FIXTURE = "acceptance-runner/runner.feature";

  @Test
  void leavesPendingScenariosOut() {
    assertThat(startedScenarioTags())
        .containsOnlyKeys("a unit scenario", "an integration scenario");
  }

  @Test
  void carriesTheGherkinTagsOfEachScenarioAsJunitTags() {
    assertThat(startedScenarioTags())
        .containsEntry("a unit scenario", Set.of("acceptance"))
        .containsEntry("an integration scenario", Set.of("acceptance", "integration"));
  }

  private static Map<String, Set<String>> startedScenarioTags() {
    return EngineTestKit.engine("cucumber")
        .enableImplicitConfigurationParameters(true)
        .selectors(selectClasspathResource(FIXTURE))
        .execute()
        .testEvents()
        .started()
        .stream()
        .map(Event::getTestDescriptor)
        .collect(
            Collectors.toMap(
                TestDescriptor::getDisplayName,
                descriptor ->
                    descriptor.getTags().stream()
                        .map(TestTag::getName)
                        .collect(Collectors.toSet())));
  }
}
