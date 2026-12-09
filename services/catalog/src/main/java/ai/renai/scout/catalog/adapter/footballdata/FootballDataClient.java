// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.domain.DataProviderUnavailableError;
import ai.renai.scout.catalog.domain.TokenBucket;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class FootballDataClient {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final String AUTH_HEADER = "X-Auth-Token";
  private static final String INVALID_RESPONSE = "invalid-response";
  private static final int TOO_MANY_REQUESTS = 429;
  private static final int DEL = 0x7F;
  private static final Pattern DELAY_SECONDS = Pattern.compile("\\d{1,9}");
  private static final Duration UNKNOWN_RETRY_AFTER = Duration.ofMinutes(1);
  private static final String DATA_PROVIDER = "football-data";
  private static final String TIMEOUT = "timeout";
  private static final String SERVER_ERROR = "server-error";
  private static final String RATE_LIMITED = "rate-limited";
  private static final String UNREACHABLE = "unreachable";
  private static final String INVALID_CREDENTIALS = "invalid-credentials";
  private static final String ACCESS_DENIED = "access-denied";
  private static final String QUOTA_WAIT_EXCEEDED = "quota-wait-exceeded";
  private static final Set<String> RETRIED = Set.of(TIMEOUT, SERVER_ERROR, RATE_LIMITED);
  private static final Set<String> OUTAGES =
      Set.of(TIMEOUT, SERVER_ERROR, RATE_LIMITED, UNREACHABLE, INVALID_CREDENTIALS, ACCESS_DENIED);

  private final FootballDataProperties properties;
  private final TokenBucket bucket;
  private final Duration quotaWait;
  private final Pause pause;
  private final HttpClient http;
  private final Retry retry;
  private final CircuitBreaker circuit;

  FootballDataClient(
      FootballDataProperties properties,
      TokenBucket bucket,
      Duration quotaWait,
      Pause pause,
      FootballDataResilienceProperties resilience) {
    this.properties = properties;
    this.bucket = bucket;
    this.quotaWait = quotaWait;
    this.pause = pause;
    this.retry = Retry.of(DATA_PROVIDER, retryConfig(resilience.retry()));
    this.circuit = CircuitBreaker.of(DATA_PROVIDER, circuitConfig(resilience.circuit()));
    this.http =
        HttpClient.newBuilder()
            .connectTimeout(properties.connectTimeout())
            .proxy(ProxySelector.getDefault())
            .build();
  }

  JsonNode get(String path, String notFound) {
    if (properties.apiKey().isBlank()) {
      throw new DataProviderFailure(
          "missing-credentials",
          "FOOTBALL_DATA_API_KEY is not set, so football-data.org is not read");
    }
    if (!properties.apiKey().chars().allMatch(FootballDataClient::isVisibleAscii)) {
      throw new DataProviderFailure(
          "invalid-configuration",
          "FOOTBALL_DATA_API_KEY has a character outside visible ASCII, such as a newline");
    }
    HttpRequest request = request(path);
    try {
      return Retry.decorateSupplier(
              retry, CircuitBreaker.decorateSupplier(circuit, () -> attempt(request, notFound)))
          .get();
    } catch (CallNotPermittedException e) {
      DataProviderUnavailableError unavailable =
          new DataProviderUnavailableError(
              "the circuit of football-data.org is open, so " + request.uri() + " was not read");
      unavailable.initCause(e);
      throw unavailable;
    }
  }

  boolean acceptsCalls() {
    if (!circuit.tryAcquirePermission()) {
      return false;
    }
    circuit.releasePermission();
    return true;
  }

  private static RetryConfig retryConfig(FootballDataResilienceProperties.Retry retry) {
    IntervalFunction backoff =
        IntervalFunction.ofExponentialRandomBackoff(
            retry.initialBackoff(), retry.multiplier(), retry.jitter());
    return RetryConfig.<JsonNode>custom()
        .maxAttempts(retry.maxAttempts())
        .retryOnException(failure -> isFailureIn(failure, RETRIED))
        .intervalBiFunction((attempt, outcome) ->
            outcome.isLeft() && isFailureIn(outcome.getLeft(), Set.of(RATE_LIMITED))
                ? 0L
                : backoff.apply(attempt))
        .build();
  }

  private static CircuitBreakerConfig circuitConfig(
      FootballDataResilienceProperties.Circuit circuit) {
    return CircuitBreakerConfig.custom()
        .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
        .slidingWindowSize(circuit.window())
        .minimumNumberOfCalls(circuit.minimumCalls())
        .failureRateThreshold(circuit.failureRate())
        .waitDurationInOpenState(circuit.openFor())
        .permittedNumberOfCallsInHalfOpenState(circuit.halfOpenCalls())
        .recordException(failure -> isFailureIn(failure, OUTAGES))
        .ignoreException(failure -> isFailureIn(failure, Set.of(QUOTA_WAIT_EXCEEDED)))
        .build();
  }

  private static boolean isFailureIn(Throwable thrown, Set<String> failures) {
    return thrown instanceof DataProviderFailure failure && failures.contains(failure.failure());
  }

  private JsonNode attempt(HttpRequest request, String notFound) {
    URI uri = request.uri();
    awaitToken(uri);
    HttpResponse<String> response = send(request);
    int status = response.statusCode();
    if (status == TOO_MANY_REQUESTS) {
      bucket.drainFor(retryAfter(response));
    }
    if (status != HttpURLConnection.HTTP_OK) {
      throw new DataProviderFailure(
          failureOf(status, notFound), "football-data.org answered " + status + " to " + uri);
    }
    try {
      return MAPPER.readTree(response.body());
    } catch (JacksonException e) {
      throw new DataProviderFailure(
          INVALID_RESPONSE, "football-data.org answered no JSON to " + uri, e);
    }
  }

  private void awaitToken(URI uri) {
    Duration waited = Duration.ZERO;
    for (Duration wait = bucket.take(); !wait.isZero(); wait = bucket.take()) {
      waited = waited.plus(wait);
      if (waited.compareTo(quotaWait) > 0) {
        throw new DataProviderFailure(
            QUOTA_WAIT_EXCEEDED,
            "no token of the football-data.org quota within " + quotaWait + " to read " + uri);
      }
      try {
        pause.pause(wait);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        CancellationException cancelled =
            new CancellationException("interrupted while waiting for a token to read " + uri);
        cancelled.initCause(e);
        throw cancelled;
      }
    }
  }

  private static Duration retryAfter(HttpResponse<String> response) {
    return response
        .headers()
        .firstValue("Retry-After")
        .filter(value -> DELAY_SECONDS.matcher(value).matches())
        .map(value -> Duration.ofSeconds(Long.parseLong(value)))
        .orElse(UNKNOWN_RETRY_AFTER);
  }

  private static boolean isVisibleAscii(int character) {
    return character > ' ' && character < DEL;
  }

  private HttpRequest request(String path) {
    try {
      return HttpRequest.newBuilder(URI.create(properties.baseUrl() + "/" + path))
          .timeout(properties.readTimeout())
          .header(AUTH_HEADER, properties.apiKey())
          .header("Accept", "application/json")
          .GET()
          .build();
    } catch (IllegalArgumentException e) {
      throw new DataProviderFailure(
          "invalid-configuration",
          "the base URL, the read timeout or the path " + path + " cannot make a request",
          e);
    }
  }

  private HttpResponse<String> send(HttpRequest request) {
    try {
      return http.send(request, HttpResponse.BodyHandlers.ofString());
    } catch (HttpTimeoutException e) {
      throw new DataProviderFailure(TIMEOUT, "no answer in time from " + request.uri(), e);
    } catch (IOException e) {
      throw new DataProviderFailure(UNREACHABLE, "could not reach " + request.uri(), e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      CancellationException cancelled =
          new CancellationException("interrupted while reading " + request.uri());
      cancelled.initCause(e);
      throw cancelled;
    }
  }

  private static String failureOf(int status, String notFound) {
    return switch (status) {
      case HttpURLConnection.HTTP_NOT_FOUND -> notFound;
      case HttpURLConnection.HTTP_BAD_REQUEST -> INVALID_CREDENTIALS;
      case HttpURLConnection.HTTP_UNAUTHORIZED -> ACCESS_DENIED;
      case HttpURLConnection.HTTP_FORBIDDEN -> "restricted-competition";
      case TOO_MANY_REQUESTS -> RATE_LIMITED;
      default ->
          status >= HttpURLConnection.HTTP_INTERNAL_ERROR ? SERVER_ERROR : "unexpected-status";
    };
  }
}
