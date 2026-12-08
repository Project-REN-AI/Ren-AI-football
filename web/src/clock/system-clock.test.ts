// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describeClockContract } from "../testing/clock-contract";
import { SystemClock } from "./system-clock";

describeClockContract("SystemClock", () => new SystemClock());
