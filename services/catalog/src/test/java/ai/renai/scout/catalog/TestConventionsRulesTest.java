// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.STRING;

import com.puppycrawl.tools.checkstyle.Checker;
import com.puppycrawl.tools.checkstyle.ConfigurationLoader;
import com.puppycrawl.tools.checkstyle.PropertiesExpander;
import com.puppycrawl.tools.checkstyle.api.AuditEvent;
import com.puppycrawl.tools.checkstyle.api.AuditListener;
import com.puppycrawl.tools.checkstyle.api.CheckstyleException;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.EvaluationResult;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Tag("architecture")
class TestConventionsRulesTest {

  private static final String CHECKSTYLE_CONFIG = "config/checkstyle-test-conventions.xml";
  private static final String FIXTURES = "src/test/resources/test-conventions/";

  @Test
  void rejectsTestcontainersWithoutTheIntegrationTag() {
    EvaluationResult result = evaluate(TestcontainersWithoutTheIntegrationTag.class);

    assertThat(result.getFailureReport().getDetails())
        .singleElement(STRING)
        .contains(TestcontainersWithoutTheIntegrationTag.class.getName())
        .contains("@Tag(\"integration\")");
  }

  @Test
  void acceptsTestcontainersTaggedIntegration() {
    EvaluationResult result = evaluate(TestcontainersTaggedIntegration.class);

    assertThat(result.hasViolation()).as(result.getFailureReport().toString()).isFalse();
  }

  @Test
  void acceptsTestcontainersNestedInsideIntegrationTaggedClass() {
    EvaluationResult result = evaluate(TestcontainersTaggedIntegration.Seeder.class);

    assertThat(result.hasViolation()).as(result.getFailureReport().toString()).isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"MockitoImport.java", "MockitoStaticImport.java", "MockitoBeanImport.java"})
  void rejectsMockLibrariesAndPointsToTheFake(String fixture) throws CheckstyleException {
    assertThat(auditWithCheckstyle(FIXTURES + fixture))
        .singleElement(STRING)
        .contains("Fake")
        .contains("ADR-0012");
  }

  @Test
  void acceptsMockLibrariesOnLinesPointingToAdr0012() throws CheckstyleException {
    assertThat(auditWithCheckstyle(FIXTURES + "MockitoWithAdrPointer.java")).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"ThreadSleep.java", "TimeUnitSleep.java", "StaticImportSleep.java"})
  void rejectsSleepInTestsAndPointsToPollingWithDeadline(String fixture)
      throws CheckstyleException {
    assertThat(auditWithCheckstyle(FIXTURES + fixture))
        .singleElement(STRING)
        .contains("Awaitility");
  }

  @Test
  void acceptsSleepInProductionCode() throws CheckstyleException {
    assertThat(auditWithCheckstyle(FIXTURES + "src/main/java/Backoff.java")).isEmpty();
  }

  private static EvaluationResult evaluate(Class<?> fixture) {
    return TestConventionsTest.testcontainersTestsAreTaggedIntegration.evaluate(
        new ClassFileImporter().importClasses(fixture));
  }

  private static List<String> auditWithCheckstyle(String fixture) throws CheckstyleException {
    Checker checker = new Checker();
    checker.setModuleClassLoader(Thread.currentThread().getContextClassLoader());
    checker.configure(
        ConfigurationLoader.loadConfiguration(
            CHECKSTYLE_CONFIG, new PropertiesExpander(new Properties())));
    MessageCollector messages = new MessageCollector();
    checker.addListener(messages);
    try {
      checker.process(List.of(new File(fixture).getAbsoluteFile()));
    } finally {
      checker.destroy();
    }
    return messages.messages;
  }

  private static final class MessageCollector implements AuditListener {
    private final List<String> messages = new ArrayList<>();

    @Override
    public void auditStarted(AuditEvent event) {}

    @Override
    public void auditFinished(AuditEvent event) {}

    @Override
    public void fileStarted(AuditEvent event) {}

    @Override
    public void fileFinished(AuditEvent event) {}

    @Override
    public void addError(AuditEvent event) {
      messages.add(event.getMessage());
    }

    @Override
    public void addException(AuditEvent event, Throwable throwable) {
      messages.add(throwable.toString());
    }
  }

  static class TestcontainersWithoutTheIntegrationTag {
    final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres");
  }

  @Tag("integration")
  static class TestcontainersTaggedIntegration {
    final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres");

    static class Seeder {
      void seed(PostgreSQLContainer postgres) {
        postgres.getJdbcUrl();
      }
    }
  }
}
