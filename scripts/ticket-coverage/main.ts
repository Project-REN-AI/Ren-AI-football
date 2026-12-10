// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { GitHub } from "../spec/github";
import { specItems, uncoveredItems } from "../spec/items";

function reject(lines: readonly string[]): never {
  console.log("ticket coverage: refused");
  for (const line of lines) console.log(`  ${line}`);
  process.exit(1);
}

const specNumber = Number(process.argv[2]);
if (!Number.isInteger(specNumber) || specNumber <= 0) reject(["usage: ticket-coverage <spec issue number>"]);

const github = GitHub.fromEnv();
const spec = await github.issue(specNumber);
if (!spec.labels.includes("spec")) reject([`#${specNumber} has no spec label`]);

const items = specItems({ body: spec.body, comments: await github.comments(specNumber) });
if (items.ids.length === 0) reject([`#${specNumber} defines no item (**US1.**, **D1.**, **T1.**)`]);
if (items.duplicates.length > 0) reject([`duplicated ids: ${items.duplicates.join(", ")}`]);

const tickets = await github.subIssues(specNumber);
const uncovered = uncoveredItems(
  items,
  tickets.map((ticket) => ticket.body),
);
if (uncovered.length > 0) {
  reject([
    `${uncovered.length} item(s) in no ticket and not declared out of scope: ${uncovered.join(", ")}`,
    "cite each in a ticket's acceptance criteria, or list it in a <!-- spec-out-of-scope --> comment on the spec",
  ]);
}

console.log(
  `ticket coverage: ok (${items.ids.length} items, ${tickets.length} tickets, ${items.outOfScope.size} out of scope)`,
);
