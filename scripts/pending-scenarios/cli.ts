// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { parseArgs } from "node:util";
import { type AffectedService, servicesAt } from "../affected-services/verdict";
import {
  describeFiling,
  type FailureSignature,
  failureSignatureOf,
  type FiledIssue,
  fileBySignature,
  type IssueState,
  type IssueTracker,
  signatureMarker,
  type TrackedIssue,
} from "../failure-reporter/issue-tracker";

const SCRIPT = "pending-scenarios";
const LABELS = ["ci-bot", "bug", "needs-triage"] as const;
const PENDING_TAG = "@pending";
const ISSUE_TAG = /^@issue-(\d+)$/;
const ISSUE_TAG_FORMAT = "@issue-<n>";
const SCENARIO_KEYWORDS = ["Scenario Outline:", "Scenario Template:", "Scenario:", "Example:"] as const;
const EXAMPLES_KEYWORDS = ["Examples:", "Scenarios:"] as const;
const DOC_STRING_DELIMITERS = ['"""', "```"] as const;
const USAGE = `usage: ${SCRIPT} --layer <layer> --run-url <url>`;

interface Scenario {
  readonly name: string;
  readonly line: number;
  readonly tags: string[];
}

interface Run {
  readonly layer: string;
  readonly sha: string;
  readonly runUrl: string;
}

interface PendingScenario extends Scenario {
  readonly service: string;
  readonly file: string;
  readonly tickets: readonly number[];
}

export interface PendingScenariosPorts {
  readonly issueTracker: IssueTracker;
  readonly cwd: string;
}

export interface PendingScenariosResult {
  readonly exitCode: 0 | 1;
  readonly output: string;
}

function git(cwd: string, ...args: string[]): string {
  const result = spawnSync("git", args, { cwd, encoding: "utf8", maxBuffer: 64 * 1024 * 1024 });
  if (result.status !== 0) throw new Error(`git ${args.join(" ")} failed: ${result.stderr.trim()}`);
  return result.stdout;
}

function featureFiles(cwd: string, { path }: AffectedService): string[] {
  const acceptance = path === "." ? "acceptance" : `${path}/acceptance`;
  return git(cwd, "ls-files", "-z", "--", `${acceptance}/`)
    .split("\0")
    .filter((file) => file.endsWith(".feature"));
}

function tagsOf(line: string): string[] {
  const tags: string[] = [];
  for (const token of line.split(/\s+/)) {
    if (token.startsWith("#")) break;
    if (token !== "") tags.push(token);
  }
  return tags;
}

function scenariosOf(text: string): Scenario[] {
  const scenarios: Scenario[] = [];
  let pendingTags: string[] = [];
  let featureTags: string[] = [];
  let ruleTags: string[] = [];
  let docStringDelimiter: string | undefined;
  for (const [index, raw] of text.split(/\r?\n/).entries()) {
    const line = raw.trim();
    if (docStringDelimiter !== undefined) {
      if (line.startsWith(docStringDelimiter)) docStringDelimiter = undefined;
      continue;
    }
    if (line === "" || line.startsWith("#")) continue;
    if (line.startsWith("@")) {
      pendingTags.push(...tagsOf(line));
      continue;
    }
    docStringDelimiter = DOC_STRING_DELIMITERS.find((delimiter) => line.startsWith(delimiter));
    const keyword = SCENARIO_KEYWORDS.find((candidate) => line.startsWith(candidate));
    if (line.startsWith("Feature:")) {
      featureTags = pendingTags;
      ruleTags = [];
    } else if (line.startsWith("Rule:")) {
      ruleTags = pendingTags;
    } else if (EXAMPLES_KEYWORDS.some((candidate) => line.startsWith(candidate))) {
      scenarios.at(-1)?.tags.push(...pendingTags);
    } else if (keyword) {
      scenarios.push({
        name: line.slice(keyword.length).trim(),
        line: index + 1,
        tags: [...featureTags, ...ruleTags, ...pendingTags],
      });
    }
    pendingTags = [];
  }
  return scenarios;
}

function pendingScenarios(cwd: string): PendingScenario[] {
  const pending: PendingScenario[] = [];
  for (const service of servicesAt("HEAD", cwd)) {
    for (const file of featureFiles(cwd, service)) {
      for (const scenario of scenariosOf(readFileSync(join(cwd, file), "utf8"))) {
        if (!scenario.tags.includes(PENDING_TAG)) continue;
        const tickets = scenario.tags.flatMap((tag) => {
          const match = ISSUE_TAG.exec(tag);
          return match ? [Number(match[1])] : [];
        });
        pending.push({ ...scenario, service: service.name, file, tickets: [...new Set(tickets)] });
      }
    }
  }
  return pending;
}

function ticketList(tickets: readonly number[]): string {
  return tickets.map((ticket) => `#${ticket}`).join(", ");
}

function occurrenceDetails(closed: readonly number[], { layer, sha, runUrl }: Run): string[] {
  return [
    `- **Tickets fechados:** ${ticketList(closed)}`,
    `- **Camada:** ${layer}`,
    `- **SHA:** \`${sha}\``,
    `- **Execução:** ${runUrl}`,
    "",
  ];
}

function issueBody(
  scenario: PendingScenario,
  details: readonly string[],
  signature: FailureSignature,
  previous: TrackedIssue | undefined,
): string {
  return [
    signatureMarker(signature),
    ...(previous ? [`Volta do cenário de #${previous.number}, que foi fechada.`, ""] : []),
    "## Cenário Pendente",
    "",
    `- **Assinatura:** \`${signature}\``,
    `- **Serviço:** \`${scenario.service}\``,
    `- **Arquivo:** \`${scenario.file}\`, linha ${scenario.line}`,
    `- **Cenário:** ${scenario.name}`,
    ...details,
    `O ticket citado em \`${ISSUE_TAG_FORMAT}\` foi fechado, mas o cenário continua com \`${PENDING_TAG}\`: o runner ainda o exclui, e o critério de aceite não roda. Ou o PR que implementou o ticket não tirou o \`${PENDING_TAG}\`, ou o ticket foi fechado sem implementá-lo.`,
    "",
  ].join("\n");
}

function filePendingScenarioWithClosedTicket(
  issueTracker: IssueTracker,
  scenario: PendingScenario,
  closed: readonly number[],
  run: Run,
): Promise<FiledIssue> {
  const signature = failureSignatureOf("pending-scenario", scenario.service, scenario.file, scenario.name);
  const details = occurrenceDetails(closed, run);
  return fileBySignature(issueTracker, signature, {
    comment: ["## Nova ocorrência", "", ...details].join("\n"),
    newIssue: (previous) => ({
      title: `ci: cenário pendente de #${closed[0]} com ticket fechado`,
      body: issueBody(scenario, details, signature, previous),
      labels: LABELS,
    }),
  });
}

function parseOptions(argv: readonly string[]): { readonly layer: string; readonly runUrl: string } {
  const { values, positionals } = parseArgs({
    args: [...argv],
    options: { layer: { type: "string" }, "run-url": { type: "string" } },
    allowPositionals: true,
  });
  const { layer, "run-url": runUrl } = values;
  if (!layer || !runUrl || positionals.length > 0) throw new Error(USAGE);
  return { layer, runUrl };
}

function message(error: unknown): string {
  return error instanceof Error ? error.message : String(error);
}

/**
 * Lists the pending scenarios (`@pending`) in the `acceptance/` directory of every service at HEAD and files a bug
 * through the IssueTracker for each one whose `@issue-<n>` ticket is closed. Exits 1 on bad arguments, a git failure,
 * or a pending scenario that cites no ticket or that cannot be checked or filed; the other scenarios are still filed.
 */
export async function runPendingScenarios(
  argv: readonly string[],
  { issueTracker, cwd }: PendingScenariosPorts,
): Promise<PendingScenariosResult> {
  let pending: PendingScenario[];
  let run: Run;
  try {
    const { layer, runUrl } = parseOptions(argv);
    pending = pendingScenarios(cwd);
    run = { layer, runUrl, sha: git(cwd, "rev-parse", "HEAD").trim() };
  } catch (error) {
    return { exitCode: 1, output: `${SCRIPT}: ${message(error)}` };
  }
  const states = new Map<number, Promise<IssueState>>();
  const stateOf = (ticket: number): Promise<IssueState> => {
    const state = states.get(ticket) ?? issueTracker.issueState(ticket);
    states.set(ticket, state);
    return state;
  };
  const lines: string[] = [];
  let failed = false;
  for (const scenario of pending) {
    const location = `${scenario.file}:${scenario.line}`;
    const subject = `${scenario.service} ${scenario.name}`;
    if (scenario.tickets.length === 0) {
      failed = true;
      lines.push(
        `${location}: pending scenario "${scenario.name}" has no ${ISSUE_TAG_FORMAT} tag naming the ticket that implements it`,
      );
      continue;
    }
    try {
      const closed: number[] = [];
      for (const ticket of scenario.tickets) if ((await stateOf(ticket)) === "closed") closed.push(ticket);
      if (closed.length === 0) {
        lines.push(`pending ${subject} (${ticketList(scenario.tickets)} open): waiting`);
        continue;
      }
      const filed = await filePendingScenarioWithClosedTicket(issueTracker, scenario, closed, run);
      lines.push(`pending ${subject} (${ticketList(closed)} closed): ${describeFiling(filed)}`);
    } catch (error) {
      failed = true;
      lines.push(`${location}: cannot file "${scenario.name}": ${message(error)}`);
    }
  }
  if (lines.length === 0) lines.push(`${SCRIPT}: no pending scenario`);
  return { exitCode: failed ? 1 : 0, output: lines.join("\n") };
}
