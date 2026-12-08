// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.EvaluationResult;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Tag("architecture")
class DiffCoverageRulesTest {

  private static final String HINT =
      "JaCoCo leaves code annotated as generated out of the Diff Coverage";

  @ParameterizedTest
  @ValueSource(
      classes = {
        ClassMarkedGenerated.class,
        MethodMarkedGenerated.class,
        ConstructorMarkedGenerated.class,
        ClassMarkedWithAnyGeneratedName.class
      })
  void rejectsTheGeneratedMarkerThatJacocoExcludes(Class<?> violation) {
    EvaluationResult result = evaluate(violation);

    assertThat(result.hasViolation()).isTrue();
    assertThat(result.getFailureReport().getDetails())
        .anySatisfy(detail -> assertThat(detail).contains(violation.getName()).contains(HINT));
  }

  @ParameterizedTest
  @ValueSource(
      classes = {Unmarked.class, MarkedGeneratedOnlyInTheSource.class, FieldMarkedGenerated.class})
  void acceptsCodeWithoutAMarkerInTheClassFile(Class<?> accepted) {
    EvaluationResult result = evaluate(accepted);

    assertThat(result.hasViolation()).as(result.getFailureReport().toString()).isFalse();
  }

  private static EvaluationResult evaluate(Class<?> fixture) {
    return ArchitectureTest.noCodeIsMarkedAsGenerated.evaluate(
        new ClassFileImporter().importClasses(fixture));
  }

  @Retention(RetentionPolicy.CLASS)
  @interface Generated {}

  @Retention(RetentionPolicy.RUNTIME)
  @interface LombokGeneratedCode {}

  @Retention(RetentionPolicy.SOURCE)
  @interface SourceOnlyGenerated {}

  @Generated
  static final class ClassMarkedGenerated {}

  static final class MethodMarkedGenerated {
    @Generated
    int answer() {
      return 42;
    }
  }

  static final class ConstructorMarkedGenerated {
    @Generated
    ConstructorMarkedGenerated() {}
  }

  @LombokGeneratedCode
  static final class ClassMarkedWithAnyGeneratedName {}

  static final class Unmarked {
    int answer() {
      return 42;
    }
  }

  @SourceOnlyGenerated
  static final class MarkedGeneratedOnlyInTheSource {}

  static final class FieldMarkedGenerated {
    @Generated final int answer = 42;
  }
}
