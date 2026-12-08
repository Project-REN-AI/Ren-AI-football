// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.EvaluationResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Tag("architecture")
class DomainDeterminismRulesTest {

  private static final String FIXTURES = "ai.renai.scout.example.domain.DeterminismRuleFixtures$";

  @ParameterizedTest
  @ValueSource(
      strings = {
        "InstantNow",
        "LocalDateNow",
        "JapaneseDateNow",
        "PlatformClock",
        "CurrentTimeMillis",
        "NanoTime",
        "InstantNowReference",
        "LocalDateNowReference",
        "CurrentTimeMillisReference",
        "NanoTimeReference",
        "NewDate",
        "CalendarInstance",
        "NewGregorianCalendar",
        "ChronologyDateNow"
      })
  void rejectsThePlatformClockInTheDomainAndPointsToTheClockPort(String fixture) {
    assertViolates(fixture, "the domain reads the time only through the Clock port");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "NewRandom",
        "NewSecureRandom",
        "ThreadLocalRandomCurrent",
        "DefaultRandomGenerator",
        "MathRandom",
        "RandomUuid",
        "ShuffleWithoutGenerator",
        "RandomUuidReference",
        "MathRandomReference",
        "SplittableGeneratorOf",
        "JumpableGeneratorOf",
        "LeapableGeneratorOf",
        "StreamableGeneratorOf"
      })
  void rejectsPlatformRandomnessInTheDomainAndPointsToTheGeneratorPort(String fixture) {
    assertViolates(fixture, "the domain draws randomness only through a generator port");
  }

  @ParameterizedTest
  @ValueSource(strings = {"ClockPort", "TimeValues", "UuidValues"})
  void acceptsTheClockPortAndDeterministicValuesInTheDomain(String fixture) {
    EvaluationResult result = evaluate(fixture);

    assertThat(result.hasViolation()).as(result.getFailureReport().toString()).isFalse();
  }

  private static void assertViolates(String fixture, String hint) {
    EvaluationResult result = evaluate(fixture);

    assertThat(result.hasViolation()).isTrue();
    assertThat(result.getFailureReport().getDetails())
        .allSatisfy(detail -> assertThat(detail).contains(FIXTURES + fixture))
        .anySatisfy(detail -> assertThat(detail).contains(hint));
  }

  private static EvaluationResult evaluate(String fixture) {
    String name = FIXTURES + fixture;
    var fixtureClass =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.ONLY_INCLUDE_TESTS)
            .importPackages("ai.renai.scout.example.domain")
            .that(DescribedPredicate.describe(name, javaClass -> javaClass.getName().equals(name)));
    assertThat(fixtureClass).as("fixture %s", name).hasSize(1);
    return ArchitectureTest.domainReadsNeitherThePlatformClockNorRandomness.evaluate(fixtureClass);
  }
}
