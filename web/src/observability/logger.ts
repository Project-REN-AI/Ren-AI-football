// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { context, trace } from "@opentelemetry/api";
import { serviceName } from "./service-name";

type Level = "DEBUG" | "INFO" | "WARN" | "ERROR";

type Attributes = Readonly<Record<string, string | number | boolean>>;

function write(level: Level, message: string, attributes: Attributes): void {
  const span = trace.getSpanContext(context.active());
  const line = {
    ...attributes,
    timestamp: new Date().toISOString(),
    level,
    message,
    service: serviceName(),
    ...(span === undefined ? {} : { trace_id: span.traceId, span_id: span.spanId }),
  };
  process.stdout.write(`${JSON.stringify(line)}\n`);
}

/**
 * Writes one JSON line per event to stdout with `timestamp` (RFC 3339, UTC), `level`, `message`, `service`,
 * the given attributes and, inside an active span, `trace_id` and `span_id`.
 * Attributes never replace those fields. Callers must not pass request bodies, secrets or authorization headers.
 */
export const logger = {
  debug: (message: string, attributes: Attributes = {}) => write("DEBUG", message, attributes),
  info: (message: string, attributes: Attributes = {}) => write("INFO", message, attributes),
  warn: (message: string, attributes: Attributes = {}) => write("WARN", message, attributes),
  error: (message: string, attributes: Attributes = {}) => write("ERROR", message, attributes),
};
