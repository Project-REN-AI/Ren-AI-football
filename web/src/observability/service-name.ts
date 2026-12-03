// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

const defaultServiceName = "web";

/** The OpenTelemetry `service.name` of this service: `OTEL_SERVICE_NAME` when set, otherwise `web`. */
export function serviceName(): string {
  return process.env["OTEL_SERVICE_NAME"] || defaultServiceName;
}
