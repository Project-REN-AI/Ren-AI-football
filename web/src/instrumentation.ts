// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { registerOTel } from "@vercel/otel";
import { serviceName } from "./observability/service-name";

function hasOtlpEndpoint(): boolean {
  return Boolean(process.env["OTEL_EXPORTER_OTLP_ENDPOINT"] || process.env["OTEL_EXPORTER_OTLP_TRACES_ENDPOINT"]);
}

/**
 * Next.js instrumentation hook: registers OpenTelemetry with W3C propagation, configured by the standard `OTEL_*`
 * variables. Sampling is `parentbased_always_on` unless `OTEL_TRACES_SAMPLER` says otherwise.
 * Without an OTLP endpoint, spans still carry trace context but nothing is exported.
 */
export function register(): void {
  registerOTel({
    serviceName: serviceName(),
    // @vercel/otel falls back to always_on and to an OTLP exporter on localhost:4318: https://github.com/vercel/otel/blob/main/packages/otel/src/sdk.ts
    traceSampler: process.env["OTEL_TRACES_SAMPLER"] ? "auto" : "parentbased_always_on",
    ...(hasOtlpEndpoint() ? {} : { spanProcessors: [] }),
  });
}
