// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { afterEach, beforeEach, describe, expect, it } from "vitest";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));
const PYTHON = "services/scouting";
const JAVA = "services/catalog";
const JAVA_FILE = `${JAVA}/src/main/java/ai/renai/football/catalog/Catalog.java`;
const GO = "services/ingestion";
const GO_MODULE = "github.com/Project-REN-AI/Ren-AI-football/services/ingestion";

let repo: string;
let reports: string;

function git(...args: string[]): string {
  const result = spawnSync("git", args, { cwd: repo, encoding: "utf8" });
  if (result.status !== 0) throw new Error(`git ${args.join(" ")}: ${result.stderr}`);
  return result.stdout.trim();
}

function write(path: string, lines: readonly string[]): void {
  const absolute = join(repo, path);
  mkdirSync(dirname(absolute), { recursive: true });
  writeFileSync(absolute, lines.join("\n") + "\n");
}

function commit(message: string): string {
  git("add", "--all");
  git("commit", "--quiet", "--allow-empty", "-m", message);
  return git("rev-parse", "HEAD");
}

function report(name: string, content: string): string {
  const path = join(reports, name);
  writeFileSync(path, content);
  return path;
}

function lcov(file: string, hits: Readonly<Record<number, number>>): string {
  const lines = Object.entries(hits).map(([line, count]) => `DA:${line},${count}`);
  return ["TN:", `SF:${file}`, ...lines, "end_of_record", ""].join("\n");
}

function jacoco(packageName: string, sourceFile: string, hits: Readonly<Record<number, number>>): string {
  const lines = Object.entries(hits).map(
    ([line, count]) => `<line nr="${line}" mi="${count > 0 ? 0 : 2}" ci="${count > 0 ? 2 : 0}" mb="0" cb="0"/>`,
  );
  return [
    '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>',
    '<!DOCTYPE report PUBLIC "-//JACOCO//DTD Report 1.1//EN" "report.dtd">',
    '<report name="catalog">',
    '<sessioninfo id="fixture" start="0" dump="1"/>',
    `<package name="${packageName}">`,
    `<class name="${packageName}/Catalog" sourcefilename="${sourceFile}">`,
    '<method name="run" desc="()V" line="2"><counter type="LINE" missed="1" covered="1"/></method>',
    "</class>",
    `<sourcefile name="${sourceFile}">`,
    ...lines,
    '<counter type="LINE" missed="1" covered="1"/>',
    "</sourcefile>",
    "</package>",
    "</report>",
    "",
  ].join("\n");
}

function coverprofile(file: string, blocks: readonly (readonly [number, number, number])[]): string {
  const lines = blocks.map(([start, end, count]) => `${GO_MODULE}/${file}:${start}.2,${end}.10 1 ${count}`);
  return ["mode: set", ...lines, ""].join("\n");
}

function diffCoverage(...args: string[]): { exitCode: number | null; stdout: string; output: string } {
  const result = spawnSync("bun", [CLI, ...args], { cwd: repo, encoding: "utf8" });
  return { exitCode: result.status, stdout: result.stdout, output: result.stdout + result.stderr };
}

function measure(service: string, base: string, target: string, ...reportPaths: string[]) {
  return diffCoverage("--base", base, "--target", target, "--service", service, ...reportPaths);
}

function numbered(count: number, prefix: string): string[] {
  return Array.from({ length: count }, (_, index) => `${prefix}${index + 1}`);
}

beforeEach(() => {
  repo = mkdtempSync(join(tmpdir(), "diff-coverage-"));
  reports = mkdtempSync(join(tmpdir(), "diff-coverage-reports-"));
  git("init", "--quiet", "--initial-branch=develop");
  git("config", "user.email", "fixture@example.com");
  git("config", "user.name", "fixture");
  git("config", "commit.gpgsign", "false");
  write("package.json", ["{}"]);
  write(`${PYTHON}/service.json`, [JSON.stringify({ language: "python", dependsOn: [] })]);
  write(`${PYTHON}/src/scouting/app.py`, ["x = 0"]);
  write(`${JAVA}/service.json`, [JSON.stringify({ language: "java", dependsOn: [] })]);
  write(JAVA_FILE, ["class Catalog {}"]);
  write(`${GO}/service.json`, [JSON.stringify({ language: "go", dependsOn: [] })]);
  write(`${GO}/internal/feed/feed.go`, ["package feed"]);
  write("web/service.json", [JSON.stringify({ language: "typescript", dependsOn: [] })]);
  write("web/src/app.ts", ["export const x = 0;"]);
});

afterEach(() => {
  rmSync(repo, { recursive: true, force: true });
  rmSync(reports, { recursive: true, force: true });
});

describe("diff coverage CLI", () => {
  describe("with an LCOV report", () => {
    it("passes when at least 90% of the changed executable lines ran", () => {
      const base = commit("base");
      write(`${PYTHON}/src/scouting/app.py`, ["x = 0", ...numbered(10, "y = ")]);
      const target = commit("add ten lines");
      const hits = { 1: 1, 2: 1, 3: 1, 4: 1, 5: 1, 6: 1, 7: 1, 8: 1, 9: 1, 10: 1, 11: 0 };

      const { exitCode, output } = measure(
        PYTHON,
        base,
        target,
        report("lcov.info", lcov("src/scouting/app.py", hits)),
      );

      expect(output).toContain("90.0% (9/10 ");
      expect(exitCode).toBe(0);
    });

    it("fails below 90% and lists the uncovered files and lines", () => {
      const base = commit("base");
      write(`${PYTHON}/src/scouting/app.py`, ["x = 0", ...numbered(10, "y = ")]);
      const target = commit("add ten lines");
      const hits = { 1: 1, 2: 1, 3: 1, 4: 1, 5: 1, 6: 1, 7: 1, 8: 1, 9: 0, 10: 1, 11: 0 };

      const { exitCode, output } = measure(
        PYTHON,
        base,
        target,
        report("lcov.info", lcov("src/scouting/app.py", hits)),
      );

      expect(output).toContain("80.0% (8/10 ");
      expect(output).toContain(`${PYTHON}/src/scouting/app.py: 9, 11`);
      expect(exitCode).toBe(1);
    });
  });

  describe("with a JaCoCo XML report", () => {
    function javaChange(): { base: string; target: string } {
      const base = commit("base");
      write(JAVA_FILE, ["class Catalog {", ...numbered(10, "  int y"), "}"]);
      return { base, target: commit("add ten lines") };
    }

    it("passes when at least 90% of the changed executable lines ran", () => {
      const { base, target } = javaChange();
      const hits = { 2: 1, 3: 1, 4: 1, 5: 1, 6: 1, 7: 1, 8: 1, 9: 1, 10: 1, 11: 1 };

      const { exitCode, output } = measure(
        JAVA,
        base,
        target,
        report("jacoco.xml", jacoco("ai/renai/football/catalog", "Catalog.java", hits)),
      );

      expect(output).toContain("100.0% (10/10 ");
      expect(exitCode).toBe(0);
    });

    it("fails below 90% and lists the uncovered files and lines", () => {
      const { base, target } = javaChange();
      const hits = { 2: 1, 3: 1, 4: 0, 5: 1, 6: 1, 7: 1, 8: 1, 9: 1, 10: 1, 11: 0 };

      const { exitCode, output } = measure(
        JAVA,
        base,
        target,
        report("jacoco.xml", jacoco("ai/renai/football/catalog", "Catalog.java", hits)),
      );

      expect(output).toContain("80.0% (8/10 ");
      expect(output).toContain(`${JAVA_FILE}: 4, 11`);
      expect(exitCode).toBe(1);
    });
  });

  describe("with a Go coverprofile", () => {
    function goChange(): { base: string; target: string } {
      const base = commit("base");
      write(`${GO}/internal/feed/feed.go`, ["package feed", "", "func Run() {", ...numbered(10, "\tx := "), "}"]);
      return { base, target: commit("add a function") };
    }

    it("passes when at least 90% of the changed executable lines ran", () => {
      const { base, target } = goChange();
      const unit = coverprofile("internal/feed/feed.go", [
        [3, 8, 1],
        [9, 13, 0],
      ]);
      const integration = coverprofile("internal/feed/feed.go", [
        [3, 8, 0],
        [9, 13, 1],
      ]);

      const { exitCode, output } = measure(
        GO,
        base,
        target,
        report("unit.out", unit),
        report("integration.out", integration),
      );

      expect(output).toContain("100.0% (11/11 ");
      expect(exitCode).toBe(0);
    });

    it("fails below 90% and lists the uncovered files and lines", () => {
      const { base, target } = goChange();
      const profile = coverprofile("internal/feed/feed.go", [
        [3, 10, 1],
        [11, 13, 0],
      ]);

      const { exitCode, output } = measure(GO, base, target, report("coverage.out", profile));

      expect(output).toContain("72.7% (8/11 ");
      expect(output).toContain(`${GO}/internal/feed/feed.go: 11, 12, 13`);
      expect(exitCode).toBe(1);
    });
  });

  it("passes when the diff has no executable line", () => {
    const base = commit("base");
    write(`${PYTHON}/src/scouting/app.py`, ["x = 0", "# a comment", ""]);
    const target = commit("add a comment");

    const { exitCode, output } = measure(
      PYTHON,
      base,
      target,
      report("lcov.info", lcov("src/scouting/app.py", { 1: 0 })),
    );

    expect(output).toContain("(0/0 ");
    expect(exitCode).toBe(0);
  });

  it.each([
    { service: PYTHON, production: "src/scouting/app.py", ignored: ["tests/test_app.py", "tests/conftest.py"] },
    {
      service: PYTHON,
      production: "src/scouting/app.py",
      ignored: ["src/scouting/test_app.py", "acceptance/steps.py"],
    },
    {
      service: JAVA,
      production: "src/main/java/A.java",
      ignored: ["src/test/java/ATest.java", "acceptance/Steps.java"],
    },
    { service: GO, production: "internal/feed/feed.go", ignored: ["internal/feed/feed_test.go", "testdata/x.go"] },
    { service: GO, production: "internal/feed/feed.go", ignored: ["acceptance/steps_test.go", "acceptance/world.go"] },
    { service: GO, production: "internal/feed/feed.go", ignored: ["internal/testsupport/fake_feed.go"] },
    { service: "web", production: "src/app.ts", ignored: ["src/app.test.ts", "src/page.test.tsx"] },
    { service: "web", production: "src/app.ts", ignored: ["src/db.integration.test.ts", "acceptance/steps.ts"] },
  ])("ignores lines of $ignored in $service", ({ service, production, ignored }) => {
    const base = commit("base");
    write(`${service}/${production}`, ["covered"]);
    for (const file of ignored) write(`${service}/${file}`, ["uncovered"]);
    const target = commit("change production, test and acceptance code");
    const reportText = [production, ...ignored]
      .map((file) => lcov(`${repo}/${service}/${file}`, { 1: file === production ? 1 : 0 }))
      .join("");

    const { exitCode, output } = measure(service, base, target, report("lcov.info", reportText));

    expect(output).toContain("100.0% (1/1 ");
    expect(exitCode).toBe(0);
  });

  it("counts only the changed lines of a renamed file, under its new path", () => {
    write(`${PYTHON}/src/scouting/app.py`, numbered(10, "x = "));
    const base = commit("base");
    git("mv", `${PYTHON}/src/scouting/app.py`, `${PYTHON}/src/scouting/core.py`);
    write(`${PYTHON}/src/scouting/core.py`, [...numbered(10, "x = "), "y = 1"]);
    const target = commit("rename and add a line");
    const hits = { 1: 0, 2: 0, 3: 0, 4: 0, 5: 0, 6: 0, 7: 0, 8: 0, 9: 0, 10: 0, 11: 1 };

    const { exitCode, output } = measure(PYTHON, base, target, report("lcov.info", lcov("src/scouting/core.py", hits)));

    expect(output).toContain("100.0% (1/1 ");
    expect(exitCode).toBe(0);
  });

  it("measures from the merge base, not from the current base", () => {
    commit("fork point");
    git("switch", "--quiet", "-c", "feature");
    write(`${PYTHON}/src/scouting/app.py`, ["x = 0", "y = 1"]);
    const target = commit("feature line");
    git("switch", "--quiet", "develop");
    write(`${PYTHON}/src/scouting/app.py`, ["x = 9"]);
    const base = commit("develop moved on");

    const { exitCode, output } = measure(
      PYTHON,
      base,
      target,
      report("lcov.info", lcov("src/scouting/app.py", { 1: 1, 2: 1 })),
    );

    expect(output).toContain("100.0% (1/1 ");
    expect(exitCode).toBe(0);
  });

  it("prints the verdict as JSON with --json", () => {
    const base = commit("base");
    write(`${PYTHON}/src/scouting/app.py`, ["x = 0", "y = 1", "z = 2"]);
    const target = commit("add two lines");

    const { exitCode, stdout } = diffCoverage(
      "--json",
      "--base",
      base,
      "--target",
      target,
      "--service",
      PYTHON,
      report("lcov.info", lcov("src/scouting/app.py", { 1: 1, 2: 1, 3: 0 })),
    );

    expect(exitCode).toBe(1);
    expect(JSON.parse(stdout)).toEqual({
      service: PYTHON,
      executable: 2,
      covered: 1,
      percent: 50,
      minimumPercent: 90,
      passed: false,
      uncovered: [{ file: `${PYTHON}/src/scouting/app.py`, lines: [3] }],
      unreported: [],
    });
  });

  it("fails with usage when an argument is missing", () => {
    const { exitCode, output } = diffCoverage("--base", "develop", "--service", PYTHON, "lcov.info");

    expect(exitCode).toBe(1);
    expect(output).toContain("usage: diff-coverage");
  });

  it("reads changed lines of a path with a space", () => {
    const base = commit("base");
    write(`${PYTHON}/src/scouting/my app.py`, ["x = 0", "y = 1"]);
    const target = commit("add a file with a space");

    const { exitCode, output } = measure(
      PYTHON,
      base,
      target,
      report("lcov.info", lcov("src/scouting/my app.py", { 1: 1, 2: 0 })),
    );

    expect(output).toContain("50.0% (1/2 ");
    expect(output).toContain(`${PYTHON}/src/scouting/my app.py: 2`);
    expect(exitCode).toBe(1);
  });

  it("counts only the changed lines of a file moved into the service from outside it", () => {
    write("lib/shared.py", numbered(10, "x = "));
    const base = commit("base");
    git("mv", "lib/shared.py", `${PYTHON}/src/scouting/shared.py`);
    write(`${PYTHON}/src/scouting/shared.py`, [...numbered(10, "x = "), "y = 1"]);
    const target = commit("move into the service and add a line");
    const hits = { 1: 0, 2: 0, 3: 0, 4: 0, 5: 0, 6: 0, 7: 0, 8: 0, 9: 0, 10: 0, 11: 1 };

    const { exitCode, output } = measure(
      PYTHON,
      base,
      target,
      report("lcov.info", lcov("src/scouting/shared.py", hits)),
    );

    expect(output).toContain("100.0% (1/1 ");
    expect(exitCode).toBe(0);
  });

  it("lists the changed production files that no report names", () => {
    const base = commit("base");
    write(`${PYTHON}/src/scouting/app.py`, ["x = 0", "y = 1"]);
    write(`${PYTHON}/src/scouting/orphan.py`, ["z = 1"]);
    const target = commit("add an unreported file");

    const { exitCode, output } = measure(
      PYTHON,
      base,
      target,
      report("lcov.info", lcov("src/scouting/app.py", { 1: 1, 2: 1 })),
    );

    expect(output).toContain("100.0% (1/1 ");
    expect(output).toContain(`not in any coverage report: ${PYTHON}/src/scouting/orphan.py`);
    expect(exitCode).toBe(0);
  });

  it("rounds the printed percentage down, so a failing verdict never prints 90.0%", () => {
    const base = commit("base");
    write(`${PYTHON}/src/scouting/app.py`, ["x = 0", ...numbered(10_000, "y = ")]);
    const target = commit("add ten thousand lines");
    const hits = Object.fromEntries(Array.from({ length: 10_000 }, (_, index) => [index + 2, index < 1001 ? 0 : 1]));

    const { exitCode, output } = measure(PYTHON, base, target, report("lcov.info", lcov("src/scouting/app.py", hits)));

    expect(output).toContain("89.9% (8999/10000 ");
    expect(exitCode).toBe(1);
  });

  it("shows the usage on an unknown option", () => {
    const { exitCode, output } = diffCoverage("--bogus", "--base", "a", "--target", "b", "--service", PYTHON, "x");

    expect(exitCode).toBe(1);
    expect(output).toContain("usage: diff-coverage");
  });
});
