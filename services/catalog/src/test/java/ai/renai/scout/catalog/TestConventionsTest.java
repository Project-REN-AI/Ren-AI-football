// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.Location;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTag;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.Optional;
import org.junit.jupiter.api.Tag;

@ArchTag("architecture")
@AnalyzeClasses(
    packagesOf = TestConventionsTest.class,
    importOptions = {
      ImportOption.OnlyIncludeTests.class,
      TestConventionsTest.DoNotIncludeRuleFixtures.class
    })
class TestConventionsTest {

  private static final String INTEGRATION = "integration";

  @ArchTest
  static final ArchRule testcontainersTestsAreTaggedIntegration =
      classes().that(useTestcontainers()).should(beTaggedIntegration()).allowEmptyShould(false);

  private static DescribedPredicate<JavaClass> useTestcontainers() {
    return DescribedPredicate.describe(
        "use Testcontainers",
        javaClass ->
            javaClass.getDirectDependenciesFromSelf().stream()
                .map(Dependency::getTargetClass)
                .anyMatch(target -> target.getPackageName().startsWith("org.testcontainers")));
  }

  private static ArchCondition<JavaClass> beTaggedIntegration() {
    return new ArchCondition<>("be tagged @Tag(\"integration\")") {
      @Override
      public void check(JavaClass javaClass, ConditionEvents events) {
        events.add(
            new SimpleConditionEvent(
                javaClass,
                isTaggedIntegration(javaClass),
                javaClass.getFullName()
                    + " uses Testcontainers, which needs Docker: tag the test class"
                    + " @Tag(\"integration\") so it runs in C2, not in C1"));
      }
    };
  }

  private static boolean isTaggedIntegration(JavaClass javaClass) {
    Optional<Tag> tag = javaClass.tryGetAnnotationOfType(Tag.class);
    if (tag.isPresent() && INTEGRATION.equals(tag.get().value())) {
      return true;
    }
    return javaClass
        .getEnclosingClass()
        .map(TestConventionsTest::isTaggedIntegration)
        .orElse(false);
  }

  static final class DoNotIncludeRuleFixtures implements ImportOption {
    @Override
    public boolean includes(Location location) {
      return !location.contains(TestConventionsRulesTest.class.getSimpleName() + "$");
    }
  }
}
