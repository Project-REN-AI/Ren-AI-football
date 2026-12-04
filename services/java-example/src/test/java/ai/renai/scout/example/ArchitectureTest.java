// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noCodeUnits;

import ai.renai.scout.example.adapter.http.ProblemMapper;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.AccessTarget.CodeUnitAccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTag;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;

@ArchTag("architecture")
@AnalyzeClasses(
    packagesOf = ArchitectureTest.class,
    importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

  @ArchTest
  static final ArchRule domainDependsOnlyOnTheJdkCoreAndJspecify =
      classes()
          .that()
          .resideInAPackage("..domain..")
          .should()
          .onlyDependOnClassesThat()
          .resideInAnyPackage(
              "..domain..",
              "java.lang..",
              "java.util..",
              "java.time..",
              "java.math..",
              "org.jspecify..")
          .allowEmptyShould(false);

  @ArchTest
  static final ArchRule domainDoesNotDependOnTheOpenTelemetrySdkNorTheBridgedLogLibrary =
      noClasses()
          .that()
          .resideInAPackage("..domain..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.opentelemetry..",
              "io.micrometer..",
              "ch.qos.logback..",
              "org.slf4j..",
              "ai.renai.scout.example.adapter.telemetry..")
          .allowEmptyShould(false);

  @ArchTest
  static final ArchRule exceptionHandlersAreDeclaredOnlyInTheProblemMapper =
      methods()
          .that()
          .areAnnotatedWith(ExceptionHandler.class)
          .should()
          .beDeclaredInClassesThat(insideTheProblemMapper())
          .allowEmptyShould(false);

  @ArchTest
  static final ArchRule errorResponsesAreBuiltOnlyInTheProblemMapper =
      noCodeUnits()
          .that()
          .areDeclaredInClassesThat(outsideTheProblemMapper())
          .should(buildAnErrorResponse())
          .allowEmptyShould(false);

  private static final Set<String> ERROR_RESPONSE_ENTITY_FACTORIES =
      Set.of(
          "badRequest",
          "notFound",
          "unprocessableContent",
          "unprocessableEntity",
          "internalServerError",
          "ofNullable");

  private static DescribedPredicate<JavaClass> insideTheProblemMapper() {
    return DescribedPredicate.describe(
        "are the ProblemMapper or nested in it", ArchitectureTest::isInsideTheProblemMapper);
  }

  private static DescribedPredicate<JavaClass> outsideTheProblemMapper() {
    return DescribedPredicate.describe(
        "are outside the ProblemMapper", javaClass -> !isInsideTheProblemMapper(javaClass));
  }

  private static boolean isInsideTheProblemMapper(JavaClass javaClass) {
    return javaClass.isEquivalentTo(ProblemMapper.class)
        || javaClass
            .getEnclosingClass()
            .map(ArchitectureTest::isInsideTheProblemMapper)
            .orElse(false);
  }

  private static ArchCondition<JavaCodeUnit> buildAnErrorResponse() {
    return new ArchCondition<>("build an error response") {
      @Override
      public void check(JavaCodeUnit codeUnit, ConditionEvents events) {
        List<JavaAccess<?>> errorResponseAccesses = errorResponseAccesses(codeUnit);
        events.add(
            new SimpleConditionEvent(
                codeUnit,
                !errorResponseAccesses.isEmpty(),
                codeUnit.getFullName()
                    + " builds an error response: "
                    + errorResponseAccesses.stream().map(JavaAccess::getDescription).toList()));
      }
    };
  }

  private static List<JavaAccess<?>> errorResponseAccesses(JavaCodeUnit codeUnit) {
    boolean setsAnErrorStatus =
        codeUnit.getFieldAccesses().stream()
            .anyMatch(access -> isErrorStatus(access.getTarget().getOwner(), access.getName()));
    return codeUnit.getAccessesFromSelf().stream()
        .filter(access -> buildsAnErrorResponse(access, setsAnErrorStatus))
        .toList();
  }

  private static boolean buildsAnErrorResponse(JavaAccess<?> access, boolean setsAnErrorStatus) {
    JavaClass owner = access.getTargetOwner();
    String name = access.getName();
    if (owner.isEquivalentTo(ProblemDetail.class)) {
      return true;
    }
    if (owner.isAssignableTo(HttpServletResponse.class)) {
      return "sendError".equals(name);
    }
    if (!owner.isEquivalentTo(ResponseEntity.class)) {
      return false;
    }
    return ERROR_RESPONSE_ENTITY_FACTORIES.contains(name)
        || ("of".equals(name) && takesAnOptional(access))
        || (setsAnErrorStatus && ("status".equals(name) || "<init>".equals(name)));
  }

  private static boolean takesAnOptional(JavaAccess<?> access) {
    return access.getTarget() instanceof CodeUnitAccessTarget target
        && target.getRawParameterTypes().stream()
            .anyMatch(type -> type.isEquivalentTo(Optional.class));
  }

  private static boolean isErrorStatus(JavaClass owner, String constant) {
    if (!owner.isEquivalentTo(HttpStatus.class)) {
      return false;
    }
    try {
      return HttpStatus.valueOf(constant).isError();
    } catch (IllegalArgumentException unknownConstant) {
      return false;
    }
  }
}
