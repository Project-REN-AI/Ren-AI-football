// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { InMemoryIssueTracker } from "../failure-reporter/in-memory-issue-tracker";
import { runPendingScenarios } from "./cli";

const GREETING_FEATURE = "services/python-example/acceptance/greeting.feature";
const RUN_URL = "https://github.com/Project-REN-AI/Ren-AI-football/actions/runs/42";
const RUN = ["--layer", "C4", "--run-url", RUN_URL];

let repo: string;

function git(...args: string[]): void {
  const result = spawnSync("git", args, { cwd: repo, encoding: "utf8" });
  if (result.status !== 0) throw new Error(`git ${args.join(" ")}: ${result.stderr}`);
}

function write(path: string, content: string): void {
  const absolute = join(repo, path);
  mkdirSync(dirname(absolute), { recursive: true });
  writeFileSync(absolute, content);
}

function commit(): void {
  git("add", "--all");
  git("commit", "--quiet", "-m", "fixture");
}

async function ticket(tracker: InMemoryIssueTracker, state: "open" | "closed"): Promise<number> {
  const { number } = await tracker.createIssue({
    title: "feat(python-example): greet by name",
    body: "## What to build",
    labels: ["ready-for-agent"],
  });
  if (state === "closed") tracker.close(number);
  return number;
}

function feature(...scenarios: string[]): string {
  return ["Feature: Greeting", "", ...scenarios, ""].join("\n");
}

async function sweep(tracker: InMemoryIssueTracker) {
  commit();
  return runPendingScenarios(RUN, { issueTracker: tracker, cwd: repo });
}

beforeEach(() => {
  repo = mkdtempSync(join(tmpdir(), "pending-scenarios-"));
  git("init", "--quiet", "--initial-branch=develop");
  git("config", "user.email", "fixture@example.com");
  git("config", "user.name", "fixture");
  git("config", "commit.gpgsign", "false");
  write("package.json", "{}\n");
  write("services/python-example/service.json", JSON.stringify({ language: "python", dependsOn: [] }));
  write("services/python-example/app.py", "x = 1\n");
  write("web/service.json", JSON.stringify({ language: "typescript", dependsOn: [] }));
  write("web/app.ts", "export {};\n");
});

afterEach(() => {
  rmSync(repo, { recursive: true, force: true });
});

describe("pending scenario sweep CLI", () => {
  it("opens a needs-triage bug issue for a pending scenario whose ticket is closed", async () => {
    const tracker = new InMemoryIssueTracker();
    const closed = await ticket(tracker, "closed");
    write(GREETING_FEATURE, feature(`  @pending @issue-${closed}`, "  Scenario: Greet by name", "    Given a name"));

    const { exitCode, output } = await sweep(tracker);

    expect(exitCode).toBe(0);
    expect(tracker.issues).toHaveLength(2);
    expect(tracker.issues[1]?.title).toBe("ci: cenário pendente de #1 com ticket fechado");
    expect(tracker.issues[1]?.labels).toEqual(["ci-bot", "bug", "needs-triage"]);
    expect(tracker.issues[1]?.body).toContain("`python-example`");
    expect(tracker.issues[1]?.body).toContain(`\`${GREETING_FEATURE}\``);
    expect(tracker.issues[1]?.body).toContain("Greet by name");
    expect(tracker.issues[1]?.body).toContain("- **Camada:** C4");
    expect(tracker.issues[1]?.body).toMatch(/- \*\*SHA:\*\* `[0-9a-f]{40}`/);
    expect(tracker.issues[1]?.body).toContain(`- **Execução:** ${RUN_URL}`);
    expect(output).toContain("pending python-example Greet by name (#1 closed): opened #2");
  });

  it("opens nothing while the ticket is open", async () => {
    const tracker = new InMemoryIssueTracker();
    const open = await ticket(tracker, "open");
    write(GREETING_FEATURE, feature(`  @pending @issue-${open}`, "  Scenario: Greet by name", "    Given a name"));

    const { exitCode, output } = await sweep(tracker);

    expect(exitCode).toBe(0);
    expect(tracker.issues).toHaveLength(1);
    expect(output).toBe("pending python-example Greet by name (#1 open): waiting");
  });

  it("comments on the open issue of the same scenario instead of opening another", async () => {
    const tracker = new InMemoryIssueTracker();
    const closed = await ticket(tracker, "closed");
    write(GREETING_FEATURE, feature(`  @pending @issue-${closed}`, "  Scenario: Greet by name", "    Given a name"));
    await sweep(tracker);
    write("web/app.ts", "export const x = 1;\n");

    const { exitCode, output } = await sweep(tracker);

    expect(exitCode).toBe(0);
    expect(tracker.issues).toHaveLength(2);
    expect(tracker.issues[1]?.comments).toHaveLength(1);
    expect(tracker.issues[1]?.comments[0]).toContain("## Nova ocorrência");
    expect(tracker.issues[1]?.comments[0]).toContain(`- **Execução:** ${RUN_URL}`);
    expect(output).toBe("pending python-example Greet by name (#1 closed): commented on #2");
  });

  it("opens a new issue citing the old one when the scenario comes back after its issue was closed", async () => {
    const tracker = new InMemoryIssueTracker();
    const closed = await ticket(tracker, "closed");
    write(GREETING_FEATURE, feature(`  @pending @issue-${closed}`, "  Scenario: Greet by name", "    Given a name"));
    await sweep(tracker);
    tracker.close(2);
    write("web/app.ts", "export const x = 1;\n");

    const { output } = await sweep(tracker);

    expect(tracker.issues).toHaveLength(3);
    expect(tracker.issues[2]?.body).toContain("#2");
    expect(output).toBe("pending python-example Greet by name (#1 closed): opened #3");
  });

  it("gives each scenario of the same closed ticket its own issue", async () => {
    const tracker = new InMemoryIssueTracker();
    const closed = await ticket(tracker, "closed");
    write(
      GREETING_FEATURE,
      feature(
        `  @pending @issue-${closed}`,
        "  Scenario: Greet by name",
        "    Given a name",
        "",
        `  @pending @issue-${closed}`,
        "  Scenario: Greet a stranger",
        "    Given no name",
      ),
    );

    const { output } = await sweep(tracker);

    expect(tracker.issues.map(({ title }) => title)).toEqual([
      "feat(python-example): greet by name",
      "ci: cenário pendente de #1 com ticket fechado",
      "ci: cenário pendente de #1 com ticket fechado",
    ]);
    expect(output).toBe(
      [
        "pending python-example Greet by name (#1 closed): opened #2",
        "pending python-example Greet a stranger (#1 closed): opened #3",
      ].join("\n"),
    );
  });

  it("fails the sweep for a pending scenario without @issue-<n> and still files the others", async () => {
    const tracker = new InMemoryIssueTracker();
    const closed = await ticket(tracker, "closed");
    write(
      GREETING_FEATURE,
      feature(
        "  @pending",
        "  Scenario: Greet by name",
        "    Given a name",
        "",
        `  @pending @issue-${closed}`,
        "  Scenario: Greet a stranger",
        "    Given no name",
      ),
    );

    const { exitCode, output } = await sweep(tracker);

    expect(exitCode).toBe(1);
    expect(output).toContain(
      `${GREETING_FEATURE}:4: pending scenario "Greet by name" has no @issue-<n> tag naming the ticket that implements it`,
    );
    expect(output).toContain("pending python-example Greet a stranger (#1 closed): opened #2");
  });

  it("fails the sweep when the cited ticket cannot be read", async () => {
    const tracker = new InMemoryIssueTracker();
    write(GREETING_FEATURE, feature("  @pending @issue-99", "  Scenario: Greet by name", "    Given a name"));

    const { exitCode, output } = await sweep(tracker);

    expect(exitCode).toBe(1);
    expect(output).toContain(`${GREETING_FEATURE}:4: cannot file "Greet by name": no issue #99`);
  });

  it("inherits @pending and @issue-<n> from the Feature and the Rule", async () => {
    const tracker = new InMemoryIssueTracker();
    const closed = await ticket(tracker, "closed");
    const open = await ticket(tracker, "open");
    write(
      GREETING_FEATURE,
      [
        `@issue-${closed}`,
        "Feature: Greeting",
        "",
        "  @pending",
        "  Rule: Names",
        "",
        "    Scenario Outline: Greet <name>",
        "      Given <name>",
        "",
        "      @pending",
        "      Examples:",
        "        | name |",
        "",
        "  Rule: Strangers",
        "",
        "    Example: Greet a stranger",
        "      Given no name",
        "",
      ].join("\n"),
    );
    write(
      "web/acceptance/home.feature",
      [
        "Feature: Home",
        "",
        `  @pending @issue-${open} # until the home screen exists`,
        "  Scenario: Show home",
        "",
      ].join("\n"),
    );

    const { exitCode, output } = await sweep(tracker);

    expect(exitCode).toBe(0);
    expect(output).toBe(
      ["pending python-example Greet <name> (#1 closed): opened #3", "pending web Show home (#2 open): waiting"].join(
        "\n",
      ),
    );
  });

  it("ignores scenario keywords inside doc strings and features outside acceptance/", async () => {
    const tracker = new InMemoryIssueTracker();
    write(
      GREETING_FEATURE,
      feature(
        "  Scenario: Greet by name",
        "    Given the text:",
        '      """',
        "      @pending",
        "      Scenario: Nope",
        '      """',
      ),
    );
    write("services/python-example/docs/greeting.feature", feature("  @pending", "  Scenario: Not acceptance"));

    const { exitCode, output } = await sweep(tracker);

    expect(exitCode).toBe(0);
    expect(output).toBe("pending-scenarios: no pending scenario");
  });

  it("finds a scenario outline made pending by the tags of its Examples", async () => {
    const tracker = new InMemoryIssueTracker();
    const closed = await ticket(tracker, "closed");
    write(
      GREETING_FEATURE,
      feature(
        "  Scenario Outline: Greet <name>",
        "    Given <name>",
        "",
        `    @pending @issue-${closed}`,
        "    Examples:",
        "      | name |",
      ),
    );

    const { output } = await sweep(tracker);

    expect(output).toBe("pending python-example Greet <name> (#1 closed): opened #2");
  });

  it.each([[[]], [["--layer", "C4"]], [[...RUN, "extra"]]])("rejects the arguments %j", async (argv) => {
    const { exitCode, output } = await runPendingScenarios(argv, {
      issueTracker: new InMemoryIssueTracker(),
      cwd: repo,
    });

    expect(exitCode).toBe(1);
    expect(output).toBe("pending-scenarios: usage: pending-scenarios --layer <layer> --run-url <url>");
  });
});
