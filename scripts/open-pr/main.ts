// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { readFileSync } from "node:fs";
import { parseArgs } from "node:util";
import { GitHub } from "../spec/github";
import { latestVerdict } from "../spec/verdict";

const TITLE = /^[a-z]+\([a-z0-9]+(?:-[a-z0-9]+)*\)!?: \S(?:.*\S)? \(#(\d+)\)$/;

function reject(lines: readonly string[]): never {
  console.log("open pr: refused");
  for (const line of lines) console.log(`  ${line}`);
  process.exit(1);
}

const { values } = parseArgs({
  options: {
    ticket: { type: "string" },
    title: { type: "string" },
    "body-file": { type: "string" },
    head: { type: "string" },
    base: { type: "string", default: "develop" },
  },
});
const ticket = Number(values.ticket);
const { title, head, base } = values;
if (!Number.isInteger(ticket) || ticket <= 0 || !title || !values["body-file"] || !head) {
  reject(["usage: open-pr --ticket <n> --title '<type(scope): subject (#n)>' --body-file <file> --head <branch>"]);
}
const body = readFileSync(values["body-file"], "utf8");

const problems: string[] = [];
const titleTicket = TITLE.exec(title)?.[1];
if (titleTicket === undefined) problems.push(`title must be type(scope): subject (#${ticket})`);
else if (Number(titleTicket) !== ticket) problems.push(`title cites #${titleTicket}, not #${ticket}`);
if (!new RegExp(`^Closes #${ticket}$`, "m").test(body)) problems.push(`body has no line Closes #${ticket}`);
if (problems.length > 0) reject(problems);

const github = GitHub.fromEnv();
const sha = await github.branchHead(head);
const verdict = latestVerdict(await github.comments(ticket));
if (verdict === undefined) reject([`#${ticket} has no reviewer verdict; run the revisor in a new session`]);
if (verdict.outcome !== "limpo")
  reject([`the last verdict on #${ticket} returns ${verdict.findings.length} finding(s)`]);
if (verdict.sha !== sha)
  reject([`the clean verdict is for ${verdict.sha}, but ${head} is at ${sha}; review the new head`]);

const url = await github.openPullRequest({ title, body, head, base });
console.log(`open pr: ok (${url})`);
