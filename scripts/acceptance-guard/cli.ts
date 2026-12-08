// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { parseArgs } from "node:util";
import { parseFeature } from "./gherkin";

const SCRIPT = "acceptance-guard";
const USAGE = `usage: ${SCRIPT} --base <ref> --target <ref> --title <pull request title>`;
const ACCEPTANCE_TITLE = /^test\(acceptance\)!?: /;
const PENDING = "@pending";
const ISSUE_TAG = /^@issue-[1-9]\d*$/;
const ISSUE_TAG_FORM = "@issue-<n>";
const ACCEPTANCE_PR_ADVICE = `A test(acceptance) PR only adds acceptance tests: move the implementation into its own PR, and tag every new scenario ${PENDING} and ${ISSUE_TAG_FORM} with the ticket that will make it pass (ADR-0014).`;
const PROTECTED_ADVICE =
  "Acceptance tests are protected: if a scenario or its steps are wrong, open an issue against the acceptance test instead of editing it (ADR-0014).";
const ONLY_PENDING_REMOVAL = `only removing ${PENDING} is allowed under acceptance/`;
const MAX_GIT_OUTPUT = 64 * 1024 * 1024;
const HUNK_HEADER = /^@@ -(?<removedAt>\d+)(?:,\d+)? \+(?<addedAt>\d+)(?:,(?<addedCount>\d+))? @@/;
const LEADING_PENDING = /^(\s*)@pending\s+/;
const INNER_PENDING = /\s+@pending(?=\s|$)/;

export interface AcceptanceGuardPorts {
  readonly cwd: string;
}

export interface AcceptanceGuardResult {
  readonly exitCode: 0 | 1;
  readonly output: string;
}

interface Violation {
  readonly path: string;
  readonly line?: number;
  readonly message: string;
}

interface Hunk {
  readonly line: number;
  readonly removedAt: number;
  readonly removed: string[];
  readonly added: string[];
}

interface Comparison {
  readonly cwd: string;
  readonly mergeBase: string;
  readonly target: string;
}

function tryGit(
  cwd: string,
  args: readonly string[],
): { readonly ok: boolean; readonly stdout: string; readonly stderr: string } {
  const result = spawnSync("git", args, { cwd, encoding: "utf8", maxBuffer: MAX_GIT_OUTPUT });
  return { ok: result.status === 0, stdout: result.stdout, stderr: result.stderr };
}

function git(cwd: string, ...args: string[]): string {
  const { ok, stdout, stderr } = tryGit(cwd, args);
  if (!ok) throw new Error(`git ${args.join(" ")} failed: ${stderr.trim()}`);
  return stdout;
}

function changedPaths({ cwd, mergeBase, target }: Comparison): string[] {
  return git(cwd, "diff", "--no-renames", "--name-only", "-z", mergeBase, target)
    .split("\0")
    .filter((path) => path !== "");
}

function isAcceptance(path: string): boolean {
  return path.split("/").slice(0, -1).includes("acceptance");
}

function isFeature(path: string): boolean {
  return path.endsWith(".feature");
}

function contentAt({ cwd }: Comparison, ref: string, path: string): string | undefined {
  const { ok, stdout } = tryGit(cwd, ["show", `${ref}:${path}`]);
  return ok ? stdout : undefined;
}

function untaggedNewScenarios(comparison: Comparison, path: string): Violation[] {
  const feature = contentAt(comparison, comparison.target, path);
  if (feature === undefined) return [];
  const existing = new Map<string, number>();
  for (const { name } of parseFeature(contentAt(comparison, comparison.mergeBase, path) ?? "").scenarios) {
    existing.set(name, (existing.get(name) ?? 0) + 1);
  }
  return parseFeature(feature)
    .scenarios.filter(({ name }) => {
      const count = existing.get(name) ?? 0;
      existing.set(name, count - 1);
      return count <= 0;
    })
    .flatMap(({ name, line, tags }) => {
      const missing = [
        ...(tags.has(PENDING) ? [] : [PENDING]),
        ...([...tags].some((tag) => ISSUE_TAG.test(tag)) ? [] : [ISSUE_TAG_FORM]),
      ];
      return missing.length === 0
        ? []
        : [{ path, line, message: `new scenario "${name}" missing ${missing.join(" and ")}` }];
    });
}

function acceptancePrViolations(comparison: Comparison): Violation[] {
  return changedPaths(comparison).flatMap((path) => {
    if (!isAcceptance(path)) return [{ path, message: "outside acceptance/" }];
    return isFeature(path) ? untaggedNewScenarios(comparison, path) : [];
  });
}

function hunksOf(diff: string): Hunk[] {
  const hunks: Hunk[] = [];
  for (const line of diff.split("\n")) {
    const header = HUNK_HEADER.exec(line)?.groups;
    if (header !== undefined) {
      const { removedAt = "0", addedAt = "0", addedCount = "1" } = header;
      hunks.push({
        line: Number(addedCount === "0" ? removedAt : addedAt),
        removedAt: Number(removedAt),
        removed: [],
        added: [],
      });
      continue;
    }
    const hunk = hunks.at(-1);
    if (hunk === undefined) continue;
    if (line.startsWith("-")) hunk.removed.push(line.slice(1));
    if (line.startsWith("+")) hunk.added.push(line.slice(1));
  }
  return hunks;
}

function withoutPending(line: string): string | undefined {
  if (line.trim() === PENDING) return undefined;
  const leading = line.replace(LEADING_PENDING, "$1");
  return leading === line ? line.replace(INNER_PENDING, "") : leading;
}

function onlyRemovesPending({ removedAt, removed, added }: Hunk, tagLines: ReadonlySet<number>): boolean {
  const remaining: string[] = [];
  for (const [index, line] of removed.entries()) {
    const kept = withoutPending(line);
    if (!tagLines.has(removedAt + index) || kept === line) return false;
    if (kept !== undefined) remaining.push(kept);
  }
  return added.length === remaining.length && added.every((line, index) => line === remaining[index]);
}

function protectedFileViolations(comparison: Comparison, path: string): Violation[] {
  const { cwd, mergeBase, target } = comparison;
  const before = contentAt(comparison, mergeBase, path);
  if (before === undefined || contentAt(comparison, target, path) === undefined) {
    return [{ path, message: ONLY_PENDING_REMOVAL }];
  }
  const tagLines = isFeature(path) ? parseFeature(before).tagLines : new Set<number>();
  const hunks = hunksOf(
    git(cwd, "diff", "--no-renames", "--no-color", "--no-ext-diff", "-U0", mergeBase, target, "--", path),
  );
  if (hunks.length === 0) return [{ path, message: ONLY_PENDING_REMOVAL }];
  return hunks
    .filter((hunk) => !onlyRemovesPending(hunk, tagLines))
    .map(({ line }) => ({ path, line, message: ONLY_PENDING_REMOVAL }));
}

function otherPrViolations(comparison: Comparison): Violation[] {
  return changedPaths(comparison)
    .filter(isAcceptance)
    .flatMap((path) => protectedFileViolations(comparison, path));
}

function report(violations: readonly Violation[], advice: string): string {
  return [
    `${SCRIPT}: ${violations.length} violation(s)`,
    ...violations.map(({ path, line, message }) => `${line === undefined ? path : `${path}:${line}`}: ${message}`),
    advice,
  ].join("\n");
}

function parseOptions(argv: readonly string[]): {
  readonly base: string;
  readonly target: string;
  readonly title: string;
} {
  const { values } = parseArgs({
    args: [...argv],
    options: { base: { type: "string" }, target: { type: "string" }, title: { type: "string" } },
  });
  const { base, target, title } = values;
  if (!base || !target || title === undefined) throw new Error(USAGE);
  return { base, target, title };
}

/**
 * Judges the changes under acceptance/ between the merge base of --base and --target and --target, given the pull
 * request --title (ADR-0014). Exits 1 with every violation, or on bad arguments or a git failure.
 */
export function runAcceptanceGuard(argv: readonly string[], { cwd }: AcceptanceGuardPorts): AcceptanceGuardResult {
  let violations: Violation[];
  let advice: string;
  try {
    const { base, target, title } = parseOptions(argv);
    const comparison = { cwd, mergeBase: git(cwd, "merge-base", base, target).trim(), target };
    const acceptancePr = ACCEPTANCE_TITLE.test(title);
    violations = acceptancePr ? acceptancePrViolations(comparison) : otherPrViolations(comparison);
    advice = acceptancePr ? ACCEPTANCE_PR_ADVICE : PROTECTED_ADVICE;
  } catch (error) {
    return { exitCode: 1, output: `${SCRIPT}: ${error instanceof Error ? error.message : String(error)}` };
  }
  if (violations.length === 0) return { exitCode: 0, output: `${SCRIPT}: ok` };
  return { exitCode: 1, output: report(violations, advice) };
}
