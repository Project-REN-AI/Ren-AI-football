// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import ai.renai.scout.catalog.domain.CatalogSyncInProgressError;
import ai.renai.scout.catalog.domain.CatalogSyncNotFoundError;
import ai.renai.scout.catalog.domain.CompetitionNotFoundError;
import ai.renai.scout.catalog.domain.DataProviderUnavailableError;
import ai.renai.scout.catalog.domain.DomainError;
import ai.renai.scout.catalog.domain.MatchLinkNotFoundError;
import ai.renai.scout.catalog.domain.MatchNotFoundError;
import ai.renai.scout.catalog.domain.PlayerNotFoundError;
import ai.renai.scout.catalog.domain.ProblemCode;
import ai.renai.scout.catalog.domain.SeasonNotFoundError;
import ai.renai.scout.catalog.domain.TeamNotFoundError;
import ai.renai.scout.catalog.domain.UnknownCompetitionError;
import ai.renai.scout.catalog.domain.UnknownDataProviderError;
import com.fasterxml.jackson.annotation.JsonValue;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.core.exc.InputCoercionException;
import tools.jackson.databind.DatabindException;

/**
 * The single translator of errors into Problems, as registered in {@code
 * contracts/problem/codes.yaml}. A {@link DomainError} becomes the Problem of its {@link
 * ProblemCode}. An exception without a mapping, including a {@code DomainError} whose code has none
 * and a server error that Spring MVC raises itself, becomes {@code common.internal-error}, logged
 * once with its cause and never exposed in the response. A {@code 400} that Spring MVC raises
 * becomes {@code common.invalid-request}, with one {@code errors} item per invalid field: a {@code
 * pointer} into the body or the name of the query, path or header {@code parameter}, whether it is
 * missing, of the wrong type or outside the range its constraints accept. A {@code 404} that Spring
 * MVC raises, such as for a path without a route, becomes {@code common.not-found}, and a {@code
 * 405} becomes {@code common.method-not-allowed} with the {@code Allow} header. Other client errors
 * that Spring MVC raises keep its default {@link ProblemDetail}.
 */
@RestControllerAdvice
public class ProblemMapper extends ResponseEntityExceptionHandler {

  private static final String PROBLEM_TYPE_BASE =
      "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/";

  private static final Logger LOGGER = LoggerFactory.getLogger(ProblemMapper.class);
  private static final ProblemCode INTERNAL_ERROR = new ProblemCode("common.internal-error");
  private static final String INTERNAL_ERROR_DETAIL = "The server failed to complete the request.";
  private static final ProblemCode INVALID_REQUEST = new ProblemCode("common.invalid-request");
  private static final String INVALID_REQUEST_DETAIL =
      "The request is malformed or has invalid fields.";
  private static final String MISSING_PARAMETER_DETAIL = "The required parameter is missing.";
  private static final String WRONG_TYPE_DETAIL = "The value does not have the expected type.";
  private static final String OUT_OF_RANGE_DETAIL =
      "The value is outside the range the parameter accepts.";
  private static final String UNREADABLE_BODY_DETAIL = "The body is missing or is not valid JSON.";
  private static final ProblemCode NOT_FOUND = new ProblemCode("common.not-found");
  private static final String NOT_FOUND_DETAIL = "No resource exists at this path.";
  private static final ProblemCode METHOD_NOT_ALLOWED =
      new ProblemCode("common.method-not-allowed");
  private static final String METHOD_NOT_ALLOWED_DETAIL =
      "The resource does not support this method; see the Allow header.";
  private static final Map<ProblemCode, RegisteredProblem> REGISTERED_PROBLEMS =
      Map.ofEntries(
          Map.entry(
              INTERNAL_ERROR,
              new RegisteredProblem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Error")),
          Map.entry(
              INVALID_REQUEST, new RegisteredProblem(HttpStatus.BAD_REQUEST, "Invalid Request")),
          Map.entry(NOT_FOUND, new RegisteredProblem(HttpStatus.NOT_FOUND, "Not Found")),
          Map.entry(
              METHOD_NOT_ALLOWED,
              new RegisteredProblem(HttpStatus.METHOD_NOT_ALLOWED, "Method Not Allowed")),
          Map.entry(
              CompetitionNotFoundError.CODE,
              new RegisteredProblem(HttpStatus.NOT_FOUND, "Competition Not Found")),
          Map.entry(
              SeasonNotFoundError.CODE,
              new RegisteredProblem(HttpStatus.NOT_FOUND, "Season Not Found")),
          Map.entry(
              TeamNotFoundError.CODE,
              new RegisteredProblem(HttpStatus.NOT_FOUND, "Team Not Found")),
          Map.entry(
              PlayerNotFoundError.CODE,
              new RegisteredProblem(HttpStatus.NOT_FOUND, "Player Not Found")),
          Map.entry(
              MatchNotFoundError.CODE,
              new RegisteredProblem(HttpStatus.NOT_FOUND, "Match Not Found")),
          Map.entry(
              MatchLinkNotFoundError.CODE,
              new RegisteredProblem(HttpStatus.NOT_FOUND, "Match Link Not Found")),
          Map.entry(
              CatalogSyncNotFoundError.CODE,
              new RegisteredProblem(HttpStatus.NOT_FOUND, "Catalog Sync Not Found")),
          Map.entry(
              CatalogSyncInProgressError.CODE,
              new RegisteredProblem(HttpStatus.CONFLICT, "Catalog Sync In Progress")),
          Map.entry(
              UnknownCompetitionError.CODE,
              new RegisteredProblem(HttpStatus.UNPROCESSABLE_CONTENT, "Unknown Competition")),
          Map.entry(
              UnknownDataProviderError.CODE,
              new RegisteredProblem(HttpStatus.UNPROCESSABLE_CONTENT, "Unknown Data Provider")),
          Map.entry(
              DataProviderUnavailableError.CODE,
              new RegisteredProblem(HttpStatus.SERVICE_UNAVAILABLE, "Dependency Unavailable")));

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
      return internalError(request.getRequestURI());
    }
    return problem(error.code(), error.detail(), request.getRequestURI());
  }

  @ExceptionHandler
  ResponseEntity<ProblemDetail> unhandledExceptionToProblem(
      Exception error, HttpServletRequest request) {
    LOGGER.atError().setCause(error).log("unhandled exception");
    return internalError(request.getRequestURI());
  }

  @Override
  protected @Nullable ResponseEntity<Object> handleExceptionInternal(
      Exception error,
      @Nullable Object body,
      HttpHeaders headers,
      HttpStatusCode statusCode,
      WebRequest request) {
    if (!(request instanceof ServletWebRequest servletRequest)) {
      return super.handleExceptionInternal(error, body, headers, statusCode, request);
    }
    String path = servletRequest.getRequest().getRequestURI();
    ResponseEntity<ProblemDetail> problem;
    if (statusCode.is5xxServerError()) {
      LOGGER.atError().setCause(error).log("unhandled exception");
      problem = internalError(path);
    } else if (statusCode.isSameCodeAs(HttpStatus.BAD_REQUEST)) {
      problem = invalidRequest(error, path);
    } else if (statusCode.isSameCodeAs(HttpStatus.NOT_FOUND)) {
      problem = problem(NOT_FOUND, NOT_FOUND_DETAIL, path);
    } else if (statusCode.isSameCodeAs(HttpStatus.METHOD_NOT_ALLOWED)) {
      problem = problem(METHOD_NOT_ALLOWED, METHOD_NOT_ALLOWED_DETAIL, path);
    } else {
      return super.handleExceptionInternal(error, body, headers, statusCode, request);
    }
    return ResponseEntity.status(problem.getStatusCode()).headers(headers).body(problem.getBody());
  }

  private ResponseEntity<ProblemDetail> invalidRequest(Exception error, String path) {
    ProblemDetail problem = problemDetail(INVALID_REQUEST, INVALID_REQUEST_DETAIL, path);
    List<FieldError> errors = invalidFields(error);
    if (!errors.isEmpty()) {
      problem.setProperty("errors", errors);
    }
    return ResponseEntity.status(problem.getStatus()).body(problem);
  }

  private static List<FieldError> invalidFields(Exception error) {
    return switch (error) {
      case MissingServletRequestParameterException missing ->
          List.of(FieldError.parameter(missing.getParameterName(), MISSING_PARAMETER_DETAIL));
      case MissingRequestHeaderException missing ->
          List.of(FieldError.parameter(missing.getHeaderName(), MISSING_PARAMETER_DETAIL));
      case MissingPathVariableException missing ->
          List.of(FieldError.parameter(missing.getVariableName(), MISSING_PARAMETER_DETAIL));
      case MethodArgumentTypeMismatchException mismatch ->
          List.of(FieldError.parameter(mismatch.getName(), WRONG_TYPE_DETAIL));
      case HandlerMethodValidationException invalid ->
          invalid.getParameterValidationResults().stream()
              .map(result ->
                  FieldError.parameter(
                      parameterName(result.getMethodParameter()), OUT_OF_RANGE_DETAIL))
              .toList();
      case HttpMessageNotReadableException unreadable -> List.of(bodyFieldError(unreadable));
      default -> List.of();
    };
  }

  private static String parameterName(MethodParameter parameter) {
    return Objects.requireNonNull(
        parameter.getParameterName(), "compile with -parameters to name invalid parameters");
  }

  private static FieldError bodyFieldError(HttpMessageNotReadableException unreadable) {
    return switch (unreadable.getCause()) {
      case DatabindException invalidValue ->
          FieldError.pointer(jsonPointer(invalidValue.getPath()), WRONG_TYPE_DETAIL);
      case InputCoercionException invalidValue ->
          FieldError.pointer(jsonPointer(invalidValue.getPath()), WRONG_TYPE_DETAIL);
      case null, default -> FieldError.pointer("", UNREADABLE_BODY_DETAIL);
    };
  }

  private static String jsonPointer(List<JacksonException.Reference> path) {
    StringBuilder pointer = new StringBuilder();
    for (JacksonException.Reference reference : path) {
      String propertyName = reference.getPropertyName();
      if (propertyName != null) {
        pointer.append('/').append(propertyName.replace("~", "~0").replace("/", "~1"));
      } else if (reference.getIndex() >= 0) {
        pointer.append('/').append(reference.getIndex());
      }
    }
    return pointer.toString();
  }

  private ResponseEntity<ProblemDetail> internalError(String path) {
    return problem(INTERNAL_ERROR, INTERNAL_ERROR_DETAIL, path);
  }

  private ResponseEntity<ProblemDetail> problem(ProblemCode code, String detail, String path) {
    ProblemDetail problem = problemDetail(code, detail, path);
    return ResponseEntity.status(problem.getStatus()).body(problem);
  }

  private ProblemDetail problemDetail(ProblemCode code, String detail, String path) {
    RegisteredProblem registered = REGISTERED_PROBLEMS.get(code);
    if (registered == null) {
      throw new IllegalArgumentException("problem code without mapping: " + code);
    }
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(registered.status(), detail);
    problem.setType(URI.create(PROBLEM_TYPE_BASE + code.value() + ".md"));
    problem.setTitle(registered.title());
    problem.setInstance(URI.create(path));
    problem.setProperty("code", code.value());
    Span span = tracer.currentSpan();
    if (span != null) {
      problem.setProperty("traceId", span.context().traceId());
    }
    return problem;
  }

  private record RegisteredProblem(HttpStatus status, String title) {}

  private enum Locator {
    POINTER("pointer"),
    PARAMETER("parameter");

    private final String member;

    Locator(String member) {
      this.member = member;
    }
  }

  private record FieldError(Locator locator, String at, String detail) {

    static FieldError parameter(String name, String detail) {
      return new FieldError(Locator.PARAMETER, name, detail);
    }

    static FieldError pointer(String pointer, String detail) {
      return new FieldError(Locator.POINTER, pointer, detail);
    }

    @JsonValue
    Map<String, String> toJson() {
      return Map.of(locator.member, at, "detail", detail);
    }
  }
}
