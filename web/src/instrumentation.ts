// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { registerOTel } from "@vercel/otel";
import { serviceName } from "./observability/service-name";

/**
 * Next.js instrumentation hook: registers OpenTelemetry with W3C propagation, configured by the standard `OTEL_*`
 * variables. Sampling is `parentbased_always_on` unless `OTEL_TRACES_SAMPLER` says otherwise.
 * Without an OTLP endpoint, nothing is exported.
 */
export function register(): void {
  registerOTel({
    serviceName: serviceName(),
    // @vercel/otel falls back to always_on: https://github.com/vercel/otel/blob/main/packages/otel/src/sdk.ts
    traceSampler: process.env["OTEL_TRACES_SAMPLER"] ? "auto" : "parentbased_always_on",
  });
}
