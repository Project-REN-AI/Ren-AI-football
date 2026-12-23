// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The trace a test sends its requests in, which tells their log lines from those of other tests.
 *
 * @param id the trace id, as the {@code trace_id} of a log line carries it
 */
public record RequestTrace(String id) {

  /** The span id every {@code traceparent} names as the parent of the request. */
  public static final String PARENT_SPAN_ID = "00f067aa0ba902b7";

  private static final AtomicLong LAST = new AtomicLong();
  private static final JsonMapper JSON = JsonMapper.builder().build();

  /** Returns a trace that no other call in this JVM returns. */
  public static RequestTrace next() {
    return new RequestTrace("%032x".formatted(LAST.incrementAndGet()));
  }

  /** Returns the {@code traceparent} header that puts a request in this trace. */
  public String traceparent() {
    return "00-" + id + "-" + PARENT_SPAN_ID + "-01";
  }

  /** Returns the JSON log lines of {@code output}, whatever their trace. */
  public static List<Map<String, Object>> logLinesOfEveryTrace(CapturedOutput output) {
    return output
        .getOut()
        .lines()
        .filter(line -> line.startsWith("{"))
        .map(line -> JSON.readValue(line, new TypeReference<Map<String, Object>>() {}))
        .toList();
  }

  /**
   * Returns the JSON log lines of {@code output}, without those of any other trace. A line with no
   * {@code trace_id} stays, because a health probe is served outside any trace.
   */
  public List<Map<String, Object>> logLines(CapturedOutput output) {
    return logLinesOfEveryTrace(output).stream()
        .filter(line -> id.equals(line.getOrDefault("trace_id", id)))
        .toList();
  }
}
