// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describeTimerContract } from "../testing/timer-contract";
import { SystemTimer } from "./timer";

describeTimerContract("SystemTimer", () => ({ timer: new SystemTimer(), elapse: () => undefined }));
