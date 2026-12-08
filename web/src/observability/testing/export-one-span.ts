// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { ProxyTracerProvider, trace } from "@opentelemetry/api";
import { register } from "../../instrumentation";

register();
trace.getTracer("export-probe").startSpan("probe").end();
const registered = trace.getTracerProvider();
const provider = registered instanceof ProxyTracerProvider ? registered.getDelegate() : registered;
if (!("forceFlush" in provider) || typeof provider.forceFlush !== "function") {
  throw new Error("the registered tracer provider cannot flush its spans");
}
await provider.forceFlush();
