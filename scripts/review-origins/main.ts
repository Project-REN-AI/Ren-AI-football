// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { GitHub } from "../spec/github";
import { type FindingOrigin, parseVerdict } from "../spec/verdict";

const tickets = process.argv.slice(2).map(Number);
if (tickets.length === 0 || tickets.some((n) => !Number.isInteger(n) || n <= 0)) {
  console.log("review origins: usage: review-origins <ticket number>...");
  process.exit(1);
}

const github = GitHub.fromEnv();
const counts: Record<FindingOrigin, number> = { ticket: 0, spec: 0, codigo: 0 };
let verdicts = 0;
for (const ticket of tickets) {
  for (const verdict of (await github.comments(ticket)).map(parseVerdict)) {
    if (verdict === undefined) continue;
    verdicts += 1;
    for (const finding of verdict.findings) counts[finding.origin] += 1;
  }
}

console.log(`review origins: ${tickets.length} ticket(s), ${verdicts} verdict(s)`);
for (const [origin, count] of Object.entries(counts)) console.log(`  ${origin}: ${count}`);
