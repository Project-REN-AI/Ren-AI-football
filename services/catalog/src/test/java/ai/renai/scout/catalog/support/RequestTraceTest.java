// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintStream;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
@Isolated
@Execution(ExecutionMode.SAME_THREAD)
class RequestTraceTest {

  private static final RequestTrace ANOTHER_TEST = RequestTrace.next();

  private final RequestTrace trace = RequestTrace.next();

  @BeforeAll
  static void anotherTestLogsItsLineLate() {
    print(System.out, logLine("late", ANOTHER_TEST));
  }

  @Test
  void leavesOutTheLateLineOfAnotherTest(CapturedOutput output) {
    print(System.out, logLine("own", trace));

    assertThat(trace.logLines(output))
        .containsExactly(Map.of("message", "own", "trace_id", trace.id()));
  }

  @Test
  void everyTraceIncludesTheLateLineOfAnotherTest(CapturedOutput output) {
    assertThat(RequestTrace.logLinesOfEveryTrace(output))
        .containsExactly(Map.of("message", "late", "trace_id", ANOTHER_TEST.id()));
  }

  @Test
  void keepsTheLineWrittenOutsideAnyTrace(CapturedOutput output) {
    print(System.out, "{\"message\":\"untraced\"}");

    assertThat(trace.logLines(output)).containsExactly(Map.of("message", "untraced"));
  }

  @Test
  void leavesOutTheLinesThatAreNotJson(CapturedOutput output) {
    print(System.out, "plain text");

    assertThat(trace.logLines(output)).isEmpty();
  }

  @Test
  void eachTraceIsNew() {
    assertThat(RequestTrace.next().id()).matches("[0-9a-f]{32}").isNotEqualTo(trace.id());
  }

  private static void print(PrintStream out, String line) {
    out.println(line);
  }

  private static String logLine(String message, RequestTrace trace) {
    return "{\"message\":\"%s\",\"trace_id\":\"%s\"}".formatted(message, trace.id());
  }
}
