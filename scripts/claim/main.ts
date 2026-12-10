// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { GitHub } from "../spec/github";
import { specSections } from "../spec/items";

function reject(reason: string): never {
  console.log(`claim: refused (${reason})`);
  process.exit(1);
}

const [ticketArg, assignee] = process.argv.slice(2);
const ticketNumber = Number(ticketArg);
if (!Number.isInteger(ticketNumber) || ticketNumber <= 0 || !assignee)
  reject("usage: claim <ticket number> <assignee login>");

const github = GitHub.fromEnv();
const ticket = await github.issue(ticketNumber);
if (ticket.labels.includes("spec")) reject(`#${ticketNumber} is a spec; claim one of its tickets`);
if (ticket.state === "closed") reject(`#${ticketNumber} is closed`);
if (ticket.assignees.length > 0) reject(`#${ticketNumber} is already assigned to ${ticket.assignees.join(", ")}`);
if (ticket.openBlockers > 0) reject(`#${ticketNumber} has ${ticket.openBlockers} open blocker(s)`);

const spec = await github.parent(ticketNumber);
if (spec === undefined || !spec.labels.includes("spec")) reject(`#${ticketNumber} is not a sub-issue of a spec issue`);

await github.assign(ticketNumber, assignee);

const sections = specSections({ body: spec.body, comments: await github.comments(spec.number) });
console.log(`claim: ok (#${ticketNumber} assigned to ${assignee}, spec #${spec.number})`);
console.log(`\n# Ticket #${ticketNumber}\n\n${ticket.body}`);
console.log(`\n# Spec #${spec.number}\n\n${sections.join("\n\n")}`);
