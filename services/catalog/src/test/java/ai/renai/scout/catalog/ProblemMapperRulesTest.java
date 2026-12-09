// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@Tag("architecture")
class ProblemMapperRulesTest {

  @Test
  void rejectsAnExceptionHandlerOutsideTheProblemMapper() {
    assertViolates(
        ArchitectureTest.exceptionHandlersAreDeclaredOnlyInTheProblemMapper,
        ExceptionHandlerOutsideTheProblemMapper.class);
  }

  @ParameterizedTest
  @ValueSource(
      classes = {
        ResponseEntityExceptionHandlerOutsideTheProblemMapper.class,
        HandlerExceptionResolverOutsideTheProblemMapper.class
      })
  void rejectsAnErrorHandlerOutsideTheProblemMapper(Class<?> violation) {
    assertViolates(ArchitectureTest.theProblemMapperIsTheOnlyErrorHandler, violation);
  }

  @ParameterizedTest
  @ValueSource(
      classes = {
        BadRequestOutsideTheProblemMapper.class,
        StatusCodeOutsideTheProblemMapper.class,
        ConstructedResponseEntityOutsideTheProblemMapper.class,
        OptionalBodyOutsideTheProblemMapper.class,
        ProblemDetailOutsideTheProblemMapper.class,
        SendErrorOutsideTheProblemMapper.class,
        SetStatusOutsideTheProblemMapper.class
      })
  void rejectsAnErrorResponseOutsideTheProblemMapper(Class<?> violation) {
    assertViolates(ArchitectureTest.errorResponsesAreBuiltOnlyInTheProblemMapper, violation);
  }

  @Test
  void acceptsSuccessResponseEntitiesOutsideTheProblemMapper() {
    EvaluationResult result =
        evaluate(
            ArchitectureTest.errorResponsesAreBuiltOnlyInTheProblemMapper,
            SuccessOutsideTheProblemMapper.class);

    assertThat(result.hasViolation()).as(result.getFailureReport().toString()).isFalse();
  }

  private static void assertViolates(ArchRule rule, Class<?> violation) {
    EvaluationResult result = evaluate(rule, violation);

    assertThat(result.hasViolation()).isTrue();
    assertThat(result.getFailureReport().getDetails())
        .anySatisfy(detail -> assertThat(detail).contains(violation.getName()));
  }

  private static EvaluationResult evaluate(ArchRule rule, Class<?> fixture) {
    return rule.evaluate(new ClassFileImporter().importClasses(fixture));
  }

  static class ExceptionHandlerOutsideTheProblemMapper {
    @ExceptionHandler
    String handle(IllegalStateException error) {
      return error.getClass().getSimpleName();
    }
  }

  static class ResponseEntityExceptionHandlerOutsideTheProblemMapper
      extends ResponseEntityExceptionHandler {}

  static class HandlerExceptionResolverOutsideTheProblemMapper implements HandlerExceptionResolver {
    @Override
    public @Nullable ModelAndView resolveException(
        HttpServletRequest request,
        HttpServletResponse response,
        @Nullable Object handler,
        Exception error) {
      return null;
    }
  }

  static class BadRequestOutsideTheProblemMapper {
    ResponseEntity<String> reject() {
      return ResponseEntity.badRequest().body("rejected");
    }
  }

  static class StatusCodeOutsideTheProblemMapper {
    ResponseEntity<String> reject() {
      return ResponseEntity.status(422).body("rejected");
    }
  }

  static class ConstructedResponseEntityOutsideTheProblemMapper {
    ResponseEntity<String> reject() {
      return new ResponseEntity<>("rejected", HttpStatus.CONFLICT);
    }
  }

  static class OptionalBodyOutsideTheProblemMapper {
    ResponseEntity<String> find(Optional<String> body) {
      return ResponseEntity.of(body);
    }
  }

  static class ProblemDetailOutsideTheProblemMapper {
    ProblemDetail reject() {
      return ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
    }
  }

  static class SendErrorOutsideTheProblemMapper {
    void reject(HttpServletResponse response) throws IOException {
      response.sendError(HttpServletResponse.SC_BAD_REQUEST);
    }
  }

  static class SetStatusOutsideTheProblemMapper {
    void reject(HttpServletResponse response) {
      response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
    }
  }

  static class SuccessOutsideTheProblemMapper {
    ResponseEntity<String> read() {
      return ResponseEntity.ok("read");
    }

    ResponseEntity<String> create() {
      return ResponseEntity.created(URI.create("/greetings/1")).body("created");
    }

    ResponseEntity<Void> accept() {
      return ResponseEntity.accepted().build();
    }

    ResponseEntity<Void> delete() {
      return ResponseEntity.noContent().build();
    }
  }
}
