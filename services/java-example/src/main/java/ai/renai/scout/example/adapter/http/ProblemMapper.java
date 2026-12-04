// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.adapter.http;

import ai.renai.scout.example.domain.BlankNameError;
import ai.renai.scout.example.domain.DomainError;
import ai.renai.scout.example.domain.ProblemCode;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * The single translator of errors into Problems, as registered in {@code
 * contracts/problem/codes.yaml}. A {@link DomainError} becomes the Problem of its {@link
 * ProblemCode}; any other exception, a {@code DomainError} without a mapping included, becomes
 * {@code common.internal-error}, logged once with its cause and never exposed in the response.
 */
@RestControllerAdvice
public class ProblemMapper extends ResponseEntityExceptionHandler {

  static final String PROBLEM_TYPE_BASE =
      "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/";

  private static final Logger LOGGER = LoggerFactory.getLogger(ProblemMapper.class);
  private static final ProblemCode INTERNAL_ERROR = new ProblemCode("common.internal-error");
  private static final String INTERNAL_ERROR_DETAIL = "The server failed to complete the request.";
  private static final Map<ProblemCode, RegisteredProblem> REGISTERED_PROBLEMS =
      Map.of(
          INTERNAL_ERROR,
          new RegisteredProblem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Error"),
          BlankNameError.CODE,
          new RegisteredProblem(HttpStatus.UNPROCESSABLE_CONTENT, "Blank Name"));

  private final Tracer tracer;

  /** Creates the mapper that reads the {@code traceId} of each Problem from {@code tracer}. */
  public ProblemMapper(Tracer tracer) {
    this.tracer = tracer;
  }

  @ExceptionHandler
  ResponseEntity<ProblemDetail> domainErrorToProblem(
      DomainError error, HttpServletRequest request) {
    if (!REGISTERED_PROBLEMS.containsKey(error.code())) {
      LOGGER
          .atError()
          .setCause(error)
          .addKeyValue("problem.code", error.code().value())
          .log("domain error without problem mapping");
      return problem(INTERNAL_ERROR, INTERNAL_ERROR_DETAIL, request);
    }
    return problem(error.code(), error.detail(), request);
  }

  @ExceptionHandler
  ResponseEntity<ProblemDetail> unhandledExceptionToProblem(
      Exception error, HttpServletRequest request) {
    LOGGER.atError().setCause(error).log("unhandled exception");
    return problem(INTERNAL_ERROR, INTERNAL_ERROR_DETAIL, request);
  }

  ResponseEntity<ProblemDetail> problem(
      ProblemCode code, String detail, HttpServletRequest request) {
    RegisteredProblem registered = REGISTERED_PROBLEMS.get(code);
    if (registered == null) {
      throw new IllegalArgumentException("problem code without mapping: " + code);
    }
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(registered.status(), detail);
    problem.setType(URI.create(PROBLEM_TYPE_BASE + code.value() + ".md"));
    problem.setTitle(registered.title());
    problem.setInstance(URI.create(request.getRequestURI()));
    problem.setProperty("code", code.value());
    Span span = tracer.currentSpan();
    if (span != null) {
      problem.setProperty("traceId", span.context().traceId());
    }
    return ResponseEntity.status(registered.status()).body(problem);
  }

  private record RegisteredProblem(HttpStatus status, String title) {}
}
