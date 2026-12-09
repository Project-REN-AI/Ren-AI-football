// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.telemetry;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.event.KeyValuePair;
import org.springframework.boot.json.JsonWriter.PairExtractor;
import org.springframework.boot.logging.structured.ContextPairs;
import org.springframework.boot.logging.structured.JsonWriterStructuredLogFormatter;
import org.springframework.boot.logging.structured.StructuredLoggingJsonMembersCustomizer;
import org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetryResourceAttributes;
import org.springframework.core.env.Environment;

/**
 * Formats each Logback event as one JSON line with {@code timestamp} (RFC 3339, UTC), {@code
 * level}, {@code message}, {@code service}, the MDC entries ({@code trace_id} and {@code span_id}
 * of the active span among them), the SLF4J key-value pairs as attributes, and the {@code
 * exception.*} fields of a thrown exception.
 *
 * <p>{@code service} is the OpenTelemetry {@code service.name} of the service, so the log line and
 * the trace name the same service.
 */
public final class JsonLogFormatter extends JsonWriterStructuredLogFormatter<ILoggingEvent> {

  private static final PairExtractor<KeyValuePair> KEY_VALUE_PAIRS =
      PairExtractor.of(pair -> pair.key, pair -> pair.value);

  /**
   * Creates the formatter for the service named by the OpenTelemetry resource of {@code
   * environment}.
   */
  public JsonLogFormatter(
      Environment environment,
      ContextPairs contextPairs,
      @Nullable StructuredLoggingJsonMembersCustomizer<?> customizer) {
    super(
        members -> {
          members.add("timestamp", ILoggingEvent::getInstant).as(JsonLogFormatter::rfc3339Utc);
          members.add("level", ILoggingEvent::getLevel).as(Level::toString);
          members.add("message", ILoggingEvent::getFormattedMessage);
          members.add("service", serviceName(environment));
          members
              .add()
              .usingPairs(
                  contextPairs.flat(
                      ".",
                      pairs -> {
                        pairs.addMapEntries(ILoggingEvent::getMDCPropertyMap);
                        pairs.add(ILoggingEvent::getKeyValuePairs, KEY_VALUE_PAIRS);
                      }));
          members
              .add("exception.type", ILoggingEvent::getThrowableProxy)
              .whenNotNull()
              .as(IThrowableProxy::getClassName);
          members
              .add("exception.message", ILoggingEvent::getThrowableProxy)
              .whenNotNull()
              .as(IThrowableProxy::getMessage);
          members
              .add("exception.stacktrace", ILoggingEvent::getThrowableProxy)
              .whenNotNull()
              .as(ThrowableProxyUtil::asString);
        },
        customizer);
  }

  private static String rfc3339Utc(Instant instant) {
    return DateTimeFormatter.ISO_INSTANT.format(instant.truncatedTo(ChronoUnit.MILLIS));
  }

  private static String serviceName(Environment environment) {
    Map<String, String> attributes = new HashMap<>();
    new OpenTelemetryResourceAttributes(environment, null).applyTo(attributes::put);
    return Objects.requireNonNull(attributes.get("service.name"));
  }
}
