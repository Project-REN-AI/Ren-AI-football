// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noCodeUnits;

import ai.renai.scout.example.adapter.http.ProblemMapper;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaModifier;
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
import java.util.Set;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@ArchTag("architecture")
@AnalyzeClasses(
    packagesOf = ArchitectureTest.class,
    importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

  private static final Set<String> SUCCESS_RESPONSE_ENTITY_FACTORIES =
      Set.of("ok", "created", "accepted", "noContent");
  private static final Set<String> SERVLET_RESPONSE_STATUS_SETTERS =
      Set.of("sendError", "setStatus");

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
  static final ArchRule theProblemMapperIsTheOnlyErrorHandler =
      classes()
          .that()
          .areMetaAnnotatedWith(ControllerAdvice.class)
          .or()
          .areAssignableTo(ResponseEntityExceptionHandler.class)
          .or()
          .areAssignableTo(HandlerExceptionResolver.class)
          .or()
          .areAssignableTo(ErrorController.class)
          .should(beInside(insideTheProblemMapper()))
          .allowEmptyShould(false);

  @ArchTest
  static final ArchRule errorResponsesAreBuiltOnlyInTheProblemMapper =
      noCodeUnits()
          .that()
          .areDeclaredInClassesThat(outsideTheProblemMapper())
          .should(buildAnErrorResponse())
          .allowEmptyShould(false);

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

  private static ArchCondition<JavaClass> beInside(DescribedPredicate<JavaClass> place) {
    return new ArchCondition<>("be inside classes that " + place.getDescription()) {
      @Override
      public void check(JavaClass javaClass, ConditionEvents events) {
        events.add(
            new SimpleConditionEvent(
                javaClass,
                place.test(javaClass),
                javaClass.getFullName() + " handles errors outside the ProblemMapper"));
      }
    };
  }

  private static ArchCondition<JavaCodeUnit> buildAnErrorResponse() {
    return new ArchCondition<>("build an error response") {
      @Override
      public void check(JavaCodeUnit codeUnit, ConditionEvents events) {
        List<String> errorResponseAccesses =
            codeUnit.getAccessesFromSelf().stream()
                .filter(ArchitectureTest::buildsAnErrorResponse)
                .map(JavaAccess::getDescription)
                .toList();
        events.add(
            new SimpleConditionEvent(
                codeUnit,
                !errorResponseAccesses.isEmpty(),
                codeUnit.getFullName() + " builds an error response: " + errorResponseAccesses));
      }
    };
  }

  private static boolean buildsAnErrorResponse(JavaAccess<?> access) {
    JavaClass owner = access.getTargetOwner();
    if (owner.isEquivalentTo(ProblemDetail.class)) {
      return true;
    }
    if (owner.isAssignableTo(HttpServletResponse.class)) {
      return SERVLET_RESPONSE_STATUS_SETTERS.contains(access.getName());
    }
    return owner.isEquivalentTo(ResponseEntity.class)
        && createsResponseEntity(access)
        && !SUCCESS_RESPONSE_ENTITY_FACTORIES.contains(access.getName());
  }

  private static boolean createsResponseEntity(JavaAccess<?> access) {
    return access.getTarget().resolveMember().stream()
        .filter(JavaCodeUnit.class::isInstance)
        .map(JavaCodeUnit.class::cast)
        .anyMatch(codeUnit ->
            codeUnit.isConstructor() || codeUnit.getModifiers().contains(JavaModifier.STATIC));
  }
}
