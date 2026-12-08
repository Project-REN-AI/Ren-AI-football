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
  void leavesPendingScenariosOutAndCarriesTheCategoryTagOfEachScenario() {
    Map<String, Set<String>> started =
        EngineTestKit.engine("cucumber")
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

    assertThat(started)
        .containsOnlyKeys("a unit scenario", "an integration scenario")
        .containsEntry("an integration scenario", Set.of("integration"))
        .containsEntry("a unit scenario", Set.of());
  }
}
