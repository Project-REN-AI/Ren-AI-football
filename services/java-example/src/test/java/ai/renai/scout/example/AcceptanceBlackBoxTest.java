// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.properties.HasName;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.Location;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTag;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.List;

@ArchTag("architecture")
@AnalyzeClasses(
    packages = AcceptanceBlackBoxTest.ACCEPTANCE_PACKAGE,
    importOptions = ImportOption.OnlyIncludeTests.class)
class AcceptanceBlackBoxTest {

  static final String ACCEPTANCE_PACKAGE = "ai.renai.scout.example.acceptance";

  private static final String SERVICE_PACKAGE = "ai.renai.scout.example";
  private static final String FAKE_PREFIX = "Fake";
  private static final ImportOption TEST_CODE = new ImportOption.OnlyIncludeTests();

  @ArchTest
  static final ArchRule acceptanceTalksToTheServiceOnlyThroughItsPublicEdge =
      acceptanceReachesTheServiceOnlyThroughItsPublicEdge(
              JavaClass.Predicates.resideInAPackage(ACCEPTANCE_PACKAGE + ".."))
          .allowEmptyShould(true);

  static ArchRule acceptanceReachesTheServiceOnlyThroughItsPublicEdge(
      DescribedPredicate<JavaClass> acceptanceCode) {
    return classes()
        .that(acceptanceCode)
        .should(reachTheServiceOnlyThroughItsPublicEdge(acceptanceCode));
  }

  private static ArchCondition<JavaClass> reachTheServiceOnlyThroughItsPublicEdge(
      DescribedPredicate<JavaClass> acceptanceCode) {
    return new ArchCondition<>(
        "reach the service only through "
            + JavaExampleApplication.class.getSimpleName()
            + ", Fakes and other acceptance code") {
      @Override
      public void check(JavaClass javaClass, ConditionEvents events) {
        List<String> pastTheEdge =
            javaClass.getDirectDependenciesFromSelf().stream()
                .map(Dependency::getTargetClass)
                .map(JavaClass::getBaseComponentType)
                .filter(target -> !isOnThePublicEdge(target, acceptanceCode))
                .map(HasName::getName)
                .distinct()
                .sorted()
                .toList();
        events.add(
            new SimpleConditionEvent(
                javaClass,
                pastTheEdge.isEmpty(),
                javaClass.getFullName()
                    + " reaches past the public edge of the service into "
                    + pastTheEdge
                    + ": acceptance code talks to the service only through "
                    + JavaExampleApplication.class.getSimpleName()
                    + ", Fakes and contracts/ (ADR-0014)"));
      }
    };
  }

  private static boolean isOnThePublicEdge(
      JavaClass target, DescribedPredicate<JavaClass> acceptanceCode) {
    return !isInTheService(target)
        || target.isEquivalentTo(JavaExampleApplication.class)
        || acceptanceCode.test(target)
        || isFake(target);
  }

  private static boolean isInTheService(JavaClass javaClass) {
    String packageName = javaClass.getPackageName();
    return packageName.equals(SERVICE_PACKAGE) || packageName.startsWith(SERVICE_PACKAGE + ".");
  }

  private static boolean isFake(JavaClass javaClass) {
    return javaClass.getSimpleName().startsWith(FAKE_PREFIX)
        && javaClass
            .getSource()
            .map(source -> TEST_CODE.includes(Location.of(source.getUri())))
            .orElse(false);
  }
}
