// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { runAcceptanceGuard } from "./cli";

const { exitCode, output } = runAcceptanceGuard(process.argv.slice(2), { cwd: process.cwd() });
console.log(output);
process.exit(exitCode);
