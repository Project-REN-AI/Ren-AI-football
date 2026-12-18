// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.belongToAnyOf;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noCodeUnits;

import ai.renai.scout.catalog.adapter.http.ProblemMapper;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.base.HasDescription;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaCodeUnitAccess;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.domain.properties.HasAnnotations;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTag;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvent;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import jakarta.servlet.http.HttpServletResponse;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.time.InstantSource;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;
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

  private static final String DOMAIN = "..domain..";
  private static final Set<String> SUCCESS_RESPONSE_ENTITY_FACTORIES =
      Set.of("ok", "created", "accepted", "noContent");
  private static final Set<String> SERVLET_RESPONSE_STATUS_SETTERS =
      Set.of("sendError", "setStatus");
  private static final String CLOCK_HINT =
      ": the domain reads the time only through the Clock port";
  private static final String RANDOMNESS_HINT =
      ": the domain draws randomness only through a generator port";
  private static final List<Class<?>> PLATFORM_CLOCKS =
      List.of(InstantSource.class, Date.class, Calendar.class, TimeZone.class);
  private static final Set<String> CLOCK_READS = Set.of("now", "dateNow");
  private static final Set<String> GENERATOR_FACTORIES = Set.of("of", "getDefault");
  private static final String GENERATED_MARKER_HINT =
      ": JaCoCo leaves code annotated as generated out of the Diff Coverage, see ADR-0013";
  private static final List<Class<?>> PLATFORM_RANDOMNESS =
      List.of(
          Random.class,
          SecureRandom.class,
          SplittableRandom.class,
          ThreadLocalRandom.class,
          RandomGeneratorFactory.class);

  @ArchTest
  static final ArchRule domainDependsOnlyOnTheJdkCoreAndJspecify =
      classes()
          .that()
          .resideInAPackage(DOMAIN)
          .should()
          .onlyDependOnClassesThat(
              resideInAnyPackage(
                      DOMAIN,
                      "java.lang..",
                      "java.util..",
                      "java.time..",
                      "java.math..",
                      "org.jspecify..")
                  .or(belongToAnyOf(Normalizer.class)))
          .allowEmptyShould(false);

  @ArchTest
  static final ArchRule domainDoesNotDependOnTheOpenTelemetrySdkNorTheBridgedLogLibrary =
      noClasses()
          .that()
          .resideInAPackage(DOMAIN)
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.opentelemetry..",
              "io.micrometer..",
              "ch.qos.logback..",
              "org.slf4j..",
              "ai.renai.scout.catalog.adapter.telemetry..")
          .allowEmptyShould(false);

  @ArchTest
  static final ArchRule domainReadsNeitherThePlatformClockNorRandomness =
      classes()
          .that()
          .resideInAPackage(DOMAIN)
          .should(readNeitherThePlatformClockNorRandomness())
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

  @ArchTest
  static final ArchRule noCodeIsMarkedAsGenerated =
      classes().should(notBeMarkedAsGenerated()).allowEmptyShould(false);

  private static ArchCondition<JavaClass> notBeMarkedAsGenerated() {
    return new ArchCondition<>("not be marked as generated") {
      @Override
      public void check(JavaClass javaClass, ConditionEvents events) {
        reportGeneratedMarkers(javaClass, events);
        for (JavaCodeUnit codeUnit : javaClass.getCodeUnits()) {
          reportGeneratedMarkers(codeUnit, events);
        }
      }
    };
  }

  private static <T extends HasAnnotations<?> & HasDescription> void reportGeneratedMarkers(
      T owner, ConditionEvents events) {
    for (JavaAnnotation<?> annotation : owner.getAnnotations()) {
      if (annotation.getRawType().getSimpleName().contains("Generated")) {
        events.add(
            violation(
                owner,
                owner.getDescription() + " is annotated with @" + annotation.getRawType().getName(),
                GENERATED_MARKER_HINT));
      }
    }
  }

  private static ArchCondition<JavaClass> readNeitherThePlatformClockNorRandomness() {
    return new ArchCondition<>("read neither the platform clock nor randomness") {
      @Override
      public void check(JavaClass javaClass, ConditionEvents events) {
        for (Dependency dependency : javaClass.getDirectDependenciesFromSelf()) {
          JavaClass target = dependency.getTargetClass();
          if (PLATFORM_CLOCKS.stream().anyMatch(target::isAssignableTo)) {
            events.add(violation(dependency, dependency.getDescription(), CLOCK_HINT));
          } else if (PLATFORM_RANDOMNESS.stream().anyMatch(target::isAssignableTo)) {
            events.add(violation(dependency, dependency.getDescription(), RANDOMNESS_HINT));
          }
        }
        for (JavaCodeUnitAccess<?> access : javaClass.getCodeUnitAccessesFromSelf()) {
          if (readsThePlatformClock(access)) {
            events.add(violation(access, access.getDescription(), CLOCK_HINT));
          } else if (drawsPlatformRandomness(access)) {
            events.add(violation(access, access.getDescription(), RANDOMNESS_HINT));
          }
        }
      }
    };
  }

  private static ConditionEvent violation(Object source, String description, String hint) {
    return SimpleConditionEvent.violated(source, description + hint);
  }

  private static boolean readsThePlatformClock(JavaCodeUnitAccess<?> access) {
    JavaClass owner = access.getTargetOwner();
    String name = access.getName();
    return (owner.getPackageName().startsWith("java.time") && CLOCK_READS.contains(name))
        || (owner.isEquivalentTo(System.class)
            && (name.equals("currentTimeMillis") || name.equals("nanoTime")));
  }

  private static boolean drawsPlatformRandomness(JavaCodeUnitAccess<?> access) {
    JavaClass owner = access.getTargetOwner();
    String name = access.getName();
    return ((owner.isEquivalentTo(Math.class) || owner.isEquivalentTo(StrictMath.class))
            && name.equals("random"))
        || (owner.isEquivalentTo(UUID.class) && name.equals("randomUUID"))
        || (owner.isAssignableTo(RandomGenerator.class) && GENERATOR_FACTORIES.contains(name))
        || (owner.isEquivalentTo(Collections.class)
            && name.equals("shuffle")
            && access.getTarget().getRawParameterTypes().size() == 1);
  }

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
