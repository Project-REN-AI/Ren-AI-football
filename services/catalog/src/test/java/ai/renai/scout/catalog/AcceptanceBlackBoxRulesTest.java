// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.STRING;

import ai.renai.scout.catalog.adapter.http.CompetitionController;
import ai.renai.scout.catalog.domain.PageRequest;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.EvaluationResult;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;

@Tag("architecture")
class AcceptanceBlackBoxRulesTest {

  private static final DescribedPredicate<JavaClass> STEPS =
      DescribedPredicate.describe(
          "are acceptance steps",
          javaClass -> javaClass.getName().startsWith(Steps.class.getName() + "$"));

  @ParameterizedTest
  @ValueSource(
      classes = {
        Steps.ReachesTheDomain.class,
        Steps.ReachesAnAdapter.class,
        Steps.ReachesTestHelperNotNamedFake.class
      })
  void rejectsAcceptanceCodeReachingPastThePublicEdge(Class<?> violation) {
    assertThat(evaluate(violation).getFailureReport().getDetails())
        .isNotEmpty()
        .allSatisfy(detail -> assertThat(detail).contains(violation.getName()))
        .first(STRING)
        .contains("ADR-0014");
  }

  @ParameterizedTest
  @ValueSource(
      classes = {
        Steps.BootsTheEntryPoint.class,
        Steps.UsesFake.class,
        Steps.UsesAnotherStep.class,
        Steps.UsesLibraries.class
      })
  void acceptsAcceptanceCodeThatStaysOnThePublicEdge(Class<?> allowed) {
    EvaluationResult result = evaluate(allowed);

    assertThat(result.hasViolation()).as(result.getFailureReport().toString()).isFalse();
  }

  private static EvaluationResult evaluate(Class<?> fixture) {
    return AcceptanceBlackBoxTest.acceptanceReachesTheServiceOnlyThroughItsPublicEdge(STEPS)
        .evaluate(new ClassFileImporter().importClasses(fixture));
  }

  static final class FakeClock {
    Clock clock() {
      return Clock.systemUTC();
    }
  }

  static final class InMemoryClock {
    Clock clock() {
      return Clock.systemUTC();
    }
  }

  static final class Steps {

    private Steps() {}

    static final class ReachesTheDomain {
      int limit() {
        return new PageRequest(0, 50).limit();
      }
    }

    static final class ReachesAnAdapter {
      String name() {
        return new CompetitionController.CompetitionResponse(
                UUID.fromString("01900000-0000-7000-8000-000000000001"),
                "Premier League",
                "England")
            .name();
      }
    }

    static final class ReachesTestHelperNotNamedFake {
      Clock clock() {
        return new InMemoryClock().clock();
      }
    }

    @SpringBootTest(classes = CatalogApplication.class)
    static final class BootsTheEntryPoint {}

    static final class UsesFake {
      Clock clock() {
        return new FakeClock().clock();
      }
    }

    static final class UsesAnotherStep {
      Clock clock() {
        return new UsesFake().clock();
      }
    }

    static final class UsesLibraries {
      List<String> names() {
        return List.of("Ren Football");
      }
    }
  }
}
