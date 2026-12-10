// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { GitHub } from "../spec/github";

const ticketNumber = Number(process.argv[2]);
if (!Number.isInteger(ticketNumber) || ticketNumber <= 0) {
  console.log("spec close: usage: spec-close <closed ticket number>");
  process.exit(1);
}

const github = GitHub.fromEnv();
const spec = await github.parent(ticketNumber);
if (spec === undefined || !spec.labels.includes("spec") || spec.state === "closed") {
  console.log(`spec close: nothing to do (#${ticketNumber} has no open spec parent)`);
  process.exit(0);
}

const open = (await github.subIssues(spec.number)).filter((ticket) => ticket.state === "open");
if (open.length > 0) {
  console.log(`spec close: #${spec.number} stays open (${open.map((ticket) => `#${ticket.number}`).join(", ")} open)`);
  process.exit(0);
}

await github.comment(spec.number, `Fechada: o último ticket, #${ticketNumber}, fechou.`);
await github.close(spec.number);
console.log(`spec close: closed #${spec.number}`);
