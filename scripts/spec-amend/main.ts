// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { GitHub } from "../spec/github";
import { AMENDMENT_MARKER, citedItems } from "../spec/items";

function reject(reason: string): never {
  console.log(`spec amend: refused (${reason})`);
  process.exit(1);
}

const specNumber = Number(process.argv[2]);
if (!Number.isInteger(specNumber) || specNumber <= 0) reject("usage: spec-amend <spec issue number> < amendment.md");

const text = (await new Response(Bun.stdin.stream()).text()).trim();
const items = new Set(citedItems(text));
if (items.size === 0) reject("the amendment cites no spec item (US1, D1, T1)");

const github = GitHub.fromEnv();
const spec = await github.issue(specNumber);
if (!spec.labels.includes("spec")) reject(`#${specNumber} has no spec label`);

await github.comment(specNumber, `${AMENDMENT_MARKER}\n${text}`);

const affected = (await github.subIssues(specNumber)).filter(
  (ticket) => ticket.state === "open" && citedItems(ticket.body).some((id) => items.has(id)),
);
for (const ticket of affected) {
  await github.comment(ticket.number, `${AMENDMENT_MARKER}\nEmenda da spec #${specNumber}:\n\n${text}`);
}

const tickets = affected.map((ticket) => `#${ticket.number}`).join(", ") || "none";
console.log(`spec amend: ok (#${specNumber}, items ${[...items].join(", ")}, repeated on ${tickets})`);
