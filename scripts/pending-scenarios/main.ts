// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { gitHubIssueTrackerFromEnvironment } from "../failure-reporter/github-issue-tracker";
import { runPendingScenarios } from "./cli";

const issueTracker = gitHubIssueTrackerFromEnvironment("pending-scenarios");
const { exitCode, output } = await runPendingScenarios(process.argv.slice(2), { issueTracker, cwd: process.cwd() });
console.log(output);
process.exit(exitCode);
