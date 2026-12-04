// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;

@Tag("architecture")
class ProblemMapperRulesTest {

  @Test
  void rejectsAnExceptionHandlerOutsideTheProblemMapper() {
    assertViolates(
        ArchitectureTest.exceptionHandlersAreDeclaredOnlyInTheProblemMapper,
        ExceptionHandlerOutsideTheMapper.class);
  }

  @Test
  void rejectsAnErrorResponseEntityFactoryOutsideTheProblemMapper() {
    assertViolates(
        ArchitectureTest.errorResponsesAreBuiltOnlyInTheProblemMapper,
        BadRequestOutsideTheMapper.class);
  }

  @Test
  void rejectsAnErrorStatusResponseEntityOutsideTheProblemMapper() {
    assertViolates(
        ArchitectureTest.errorResponsesAreBuiltOnlyInTheProblemMapper,
        ErrorStatusOutsideTheMapper.class);
  }

  @Test
  void rejectsAnEmptyOptionalResponseEntityOutsideTheProblemMapper() {
    assertViolates(
        ArchitectureTest.errorResponsesAreBuiltOnlyInTheProblemMapper,
        OptionalBodyOutsideTheMapper.class);
  }

  @Test
  void rejectsProblemDetailOutsideTheProblemMapper() {
    assertViolates(
        ArchitectureTest.errorResponsesAreBuiltOnlyInTheProblemMapper,
        ProblemDetailOutsideTheMapper.class);
  }

  @Test
  void rejectsSendErrorOutsideTheProblemMapper() {
    assertViolates(
        ArchitectureTest.errorResponsesAreBuiltOnlyInTheProblemMapper,
        SentErrorOutsideTheMapper.class);
  }

  @Test
  void acceptsSuccessResponseEntityOutsideTheProblemMapper() {
    EvaluationResult result =
        ArchitectureTest.errorResponsesAreBuiltOnlyInTheProblemMapper.evaluate(
            new ClassFileImporter().importClasses(CreatedOutsideTheMapper.class));

    assertThat(result.hasViolation()).as(result.getFailureReport().toString()).isFalse();
  }

  private static void assertViolates(ArchRule rule, Class<?> violation) {
    EvaluationResult result = rule.evaluate(new ClassFileImporter().importClasses(violation));

    assertThat(result.hasViolation()).isTrue();
    assertThat(result.getFailureReport().getDetails())
        .anySatisfy(detail -> assertThat(detail).contains(violation.getName()));
  }

  static class ExceptionHandlerOutsideTheMapper {
    @ExceptionHandler
    String handle(IllegalStateException error) {
      return error.getClass().getSimpleName();
    }
  }

  static class BadRequestOutsideTheMapper {
    ResponseEntity<String> reject() {
      return ResponseEntity.badRequest().body("rejected");
    }
  }

  static class ErrorStatusOutsideTheMapper {
    ResponseEntity<String> reject() {
      return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body("rejected");
    }
  }

  static class OptionalBodyOutsideTheMapper {
    ResponseEntity<String> find(Optional<String> body) {
      return ResponseEntity.of(body);
    }
  }

  static class ProblemDetailOutsideTheMapper {
    ProblemDetail reject() {
      return ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
    }
  }

  static class SentErrorOutsideTheMapper {
    void reject(HttpServletResponse response) throws IOException {
      response.sendError(HttpServletResponse.SC_BAD_REQUEST);
    }
  }

  static class CreatedOutsideTheMapper {
    ResponseEntity<String> create() {
      return ResponseEntity.status(HttpStatus.CREATED).body("created");
    }
  }
}
