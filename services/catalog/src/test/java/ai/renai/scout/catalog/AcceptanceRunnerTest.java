// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog;

import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;
import static io.cucumber.junit.platform.engine.Constants.OBJECT_FACTORY_PROPERTY_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClasspathResource;

import io.cucumber.core.backend.DefaultObjectFactory;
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
  private static final String FIXTURE_GLUE = "ai.renai.scout.catalog.runnerfixture";

  @Test
  void leavesPendingScenariosOut() {
    assertThat(succeededScenarioTags())
        .containsOnlyKeys("a unit scenario", "an integration scenario");
  }

  @Test
  void carriesTheGherkinTagsOfEachScenarioAsJunitTags() {
    assertThat(succeededScenarioTags())
        .containsEntry("a unit scenario", Set.of("acceptance"))
        .containsEntry("an integration scenario", Set.of("acceptance", "integration"));
  }

  private static Map<String, Set<String>> succeededScenarioTags() {
    return EngineTestKit.engine("cucumber")
        .enableImplicitConfigurationParameters(true)
        .configurationParameter(GLUE_PROPERTY_NAME, FIXTURE_GLUE)
        .configurationParameter(OBJECT_FACTORY_PROPERTY_NAME, DefaultObjectFactory.class.getName())
        .selectors(selectClasspathResource(FIXTURE))
        .execute()
        .testEvents()
        .succeeded()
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
