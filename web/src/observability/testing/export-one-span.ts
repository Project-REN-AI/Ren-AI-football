// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { trace } from "@opentelemetry/api";
import { register } from "../../instrumentation";

register();
trace.getTracer("export-probe").startSpan("probe").end();
await new Promise((resolve) => setTimeout(resolve, 500));
