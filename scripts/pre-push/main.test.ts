// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { chmodSync, mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { LANGUAGES } from "../affected-services/verdict";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));
const ZERO = "0000000000000000000000000000000000000000";

const WORKFLOW = `name: ci
on: pull_request
permissions: {}
jobs:
  build:
    runs-on: ubuntu-latest
    timeout-minutes: 5
    permissions: {}
    steps:
      - run: "true"
`;

let repo: string;

function git(...args: string[]): string {
  const result = spawnSync("git", args, { cwd: repo, encoding: "utf8" });
  if (result.status !== 0) throw new Error(`git ${args.join(" ")}: ${result.stderr}`);
  return result.stdout.trim();
}

function write(path: string, content: string): void {
  const absolute = join(repo, path);
  mkdirSync(dirname(absolute), { recursive: true });
  writeFileSync(absolute, content);
}

function commit(message: string): string {
  git("add", "--all");
  git("commit", "--quiet", "--allow-empty", "-m", message);
  return git("rev-parse", "HEAD");
}

function stubScripts(prefix: string, overrides: Record<string, string> = {}): string {
  const scripts = Object.fromEntries(
    ["format:check", "typecheck", "lint", "test:unit"].map((name) => [name, `echo ran ${prefix} ${name}`]),
  );
  return `${JSON.stringify({ name: prefix, private: true, scripts: { ...scripts, ...overrides } })}\n`;
}

function prePush(stdin: string, ...args: string[]): { exitCode: number | null; output: string } {
  const env = { ...process.env, PATH: `${join(repo, ".fake-bin")}:${process.env["PATH"] ?? ""}` };
  const result = spawnSync("bun", [CLI, ...args], { cwd: repo, encoding: "utf8", input: stdin, env });
  return { exitCode: result.status, output: result.stdout + result.stderr };
}

function pushLine(target: string): string {
  return `refs/heads/feat/x ${target} refs/heads/feat/x ${ZERO}\n`;
}

beforeEach(() => {
  repo = mkdtempSync(join(tmpdir(), "pre-push-"));
  git("init", "--quiet", "--initial-branch=develop");
  git("config", "user.email", "fixture@example.com");
  git("config", "user.name", "fixture");
  git("config", "commit.gpgsign", "false");
  write(".git/info/exclude", ".fake-bin/\n");
  for (const tool of ["uv", "go", "golangci-lint"]) {
    write(`.fake-bin/${tool}`, `#!/bin/sh\necho "ran ${tool} in $(basename "$PWD") $*"\n`);
    chmodSync(join(repo, ".fake-bin", tool), 0o755);
  }
  write("package.json", "{}\n");
  write("compose.yaml", "services: {}\n");
  write("contracts/problem/codes.yaml", "codes:\n  - code: common.not-found\n    status: 404\n    title: Not Found\n");
  write("docs/problems/common.not-found.md", "# `common.not-found`\n");
  write(".github/workflows/ci.yml", WORKFLOW);
  write("scripts/package.json", stubScripts("scripts"));
  write("web/service.json", JSON.stringify({ language: "typescript", dependsOn: [] }));
  write("web/package.json", stubScripts("web"));
  write("web/app.ts", "export const x = 1;\n");
  write("services/scouting/service.json", JSON.stringify({ language: "python", dependsOn: [] }));
  write("services/scouting/app.py", "x = 1\n");
  write("services/matching/service.json", JSON.stringify({ language: "go", dependsOn: [] }));
  write("services/matching/main.go", "package main\n");
  write("services/catalog/service.json", JSON.stringify({ language: "java", dependsOn: [] }));
  write("services/catalog/mvnw", '#!/bin/sh\necho "ran mvnw in $(basename "$PWD") $*"\n');
  chmodSync(join(repo, "services/catalog/mvnw"), 0o755);
  write("services/catalog/src/Main.java", "class Main {}\n");
});

afterEach(() => {
  rmSync(repo, { recursive: true, force: true });
});

describe("pre-push CLI", () => {
  it("runs the scripts workspace and every C1 check of the affected TypeScript service", () => {
    const base = commit("base");
    write("web/app.ts", "export const x = 2;\n");
    const target = commit("change web");

    const { exitCode, output } = prePush(pushLine(target), "--base", base);

    expect(output).toContain("ran scripts format:check");
    expect(output).toContain("ran scripts test:unit");
    expect(output).toContain("workflow policy: ok");
    expect(output).toContain("compose budget: ok");
    expect(output).toContain("problem registry: ok (1 codes)");
    expect(output).toContain("runtime version: ok");
    for (const check of ["format:check", "typecheck", "lint", "test:unit"])
      expect(output).toContain(`ran web ${check}`);
    expect(output).toContain("affected services: web");
    expect(output).not.toContain("scouting");
    expect(exitCode).toBe(0);
  });

  it("fails and names the command when an affected service check fails", () => {
    const base = commit("base");
    write("web/package.json", stubScripts("web", { lint: "echo ran web lint && exit 1" }));
    const target = commit("break web lint");

    const { exitCode, output } = prePush(pushLine(target), "--base", base);

    expect(exitCode).toBe(1);
    expect(output).toContain("pre-push failed: bun run --cwd web lint");
    expect(output).not.toContain("pre-push failed: bun run --cwd web test:unit");
  });

  it("runs the C1 checks of an affected Python service through uv, as CI does", () => {
    const base = commit("base");
    write("services/scouting/app.py", "x = 2\n");
    const target = commit("change scouting");

    const { exitCode, output } = prePush(pushLine(target), "--base", base);

    for (const command of ["ruff format --check .", "ruff check .", "mypy .", "pytest -m unit"]) {
      expect(output).toContain(`--directory services/scouting run --locked ${command}`);
    }
    expect(output).not.toContain("lint-imports");
    expect(output).not.toContain("-m integration");
    expect(output).not.toContain("ran web");
    expect(exitCode).toBe(0);
  });

  it("runs the PR checks of an affected Java service through its Maven wrapper, as CI does", () => {
    const base = commit("base");
    write("services/catalog/src/Main.java", "class Main { }\n");
    const target = commit("change catalog");

    const { exitCode, output } = prePush(pushLine(target), "--base", base);

    expect(output).toContain(
      "ran mvnw in catalog --batch-mode --no-transfer-progress spotless:check test-compile checkstyle:check pmd:check",
    );
    expect(output).toContain("ran mvnw in catalog --batch-mode --no-transfer-progress test -Punit");
    expect(output).not.toContain("ran web");
    expect(exitCode).toBe(0);
  });

  it("runs the PR checks of an affected Go service with golangci-lint and go test, as CI does", () => {
    const base = commit("base");
    write("services/matching/main.go", "package main\n\nfunc main() {}\n");
    const target = commit("change matching");

    const { exitCode, output } = prePush(pushLine(target), "--base", base);

    expect(output).toContain("ran golangci-lint in matching fmt --diff");
    expect(output).toContain("ran golangci-lint in matching run");
    expect(output).toContain("ran go in matching test -p 4 ./...");
    expect(output).not.toContain("govulncheck");
    expect(output).not.toContain("ran web");
    expect(exitCode).toBe(0);
  });

  it.each(LANGUAGES)("has a path for %s, a language service.json accepts", (language) => {
    write("services/added/service.json", JSON.stringify({ language, dependsOn: [] }));
    const base = commit("base");
    write("services/added/source.txt", "x\n");
    const target = commit("change added");

    const { output } = prePush(pushLine(target), "--base", base);

    expect(output).toContain("affected services: added");
    expect(output).not.toContain("no pre-push path");
  });

  it("checks a push of HEAD, which git reports without a local branch ref", () => {
    const base = commit("base");
    write("web/app.ts", "export const x = 2;\n");
    const target = commit("change web");

    const { output } = prePush(`HEAD ${target} refs/heads/feat/x ${ZERO}\n`, "--base", base);

    expect(output).toContain("ran web test:unit");
  });

  it("checks every service when the monorepo root changed", () => {
    const base = commit("base");
    write("package.json", '{ "name": "root" }\n');
    const target = commit("change root");

    const { exitCode, output } = prePush(pushLine(target), "--base", base);

    expect(output).toContain("affected services: catalog, matching, scouting, web");
    expect(output).toContain("ran web test:unit");
    expect(output).toContain("--directory services/scouting run --locked pytest -m unit");
    expect(output).toContain("ran go in matching test -p 4 ./...");
    expect(exitCode).toBe(0);
  });

  it("fails when the push removes a problem code registered in the base", () => {
    const base = commit("base");
    write("contracts/problem/codes.yaml", "codes: []\n");
    rmSync(join(repo, "docs/problems/common.not-found.md"));
    const target = commit("remove a problem code");

    const { exitCode, output } = prePush(pushLine(target), "--base", base);

    expect(output).toContain(`code common.not-found: removed since ${base}`);
    expect(output).toMatch(/pre-push failed: bun \S+problem-registry\/main\.ts \. --base/);
    expect(exitCode).toBe(1);
  });

  it("fails when a Dockerfile leaves the runtime version its service declares", () => {
    const base = commit("base");
    write("services/scouting/.python-version", "3.13\n");
    write("services/scouting/Dockerfile", "FROM python:3.15.2-slim-trixie\n");
    const target = commit("bump the python image");

    const { exitCode, output } = prePush(pushLine(target), "--base", base);

    expect(output).toContain(
      "python:3.15.2-slim-trixie is python 3.15, services/scouting/.python-version declares 3.13",
    );
    expect(output).toMatch(/pre-push failed: bun \S+runtime-version\/main\.ts \./);
    expect(exitCode).toBe(1);
  });

  it("fails when the web uses a literal color instead of a design token", () => {
    const base = commit("base");
    write("web/src/app/page.tsx", 'export const style = { color: "#c8102e" };\n');
    const target = commit("hard-code the primary");

    const { exitCode, output } = prePush(pushLine(target), "--base", base);

    expect(output).toContain("web/src/app/page.tsx:1: literal hex color #c8102e");
    expect(output).toMatch(/pre-push failed: bun \S+check-design-tokens\/main\.ts \./);
    expect(exitCode).toBe(1);
  });

  it("runs check-comments on the lines the push adds", () => {
    const base = commit("base");
    write("web/app.ts", "// narrating the code\nexport const x = 2;\n");
    const target = commit("add a banned comment");

    const { exitCode, output } = prePush(pushLine(target), "--base", base);

    expect(exitCode).toBe(1);
    expect(output).toContain("web/app.ts:1");
    expect(output).toMatch(/pre-push failed: bun \S+check-comments\/main\.ts --base/);
  });

  it("does nothing when the push only deletes a branch", () => {
    commit("base");

    const { exitCode, output } = prePush(`(delete) ${ZERO} refs/heads/feat/x ${git("rev-parse", "HEAD")}\n`);

    expect(output).not.toContain("ran ");
    expect(exitCode).toBe(0);
  });

  it("does nothing when git sends no refs", () => {
    commit("base");

    const { exitCode, output } = prePush("");

    expect(output).not.toContain("ran ");
    expect(exitCode).toBe(0);
  });
  it("diffs against develop on the remote git pushes to when no base is given", () => {
    const base = commit("base");
    git("update-ref", "refs/remotes/upstream/develop", base);
    write("web/app.ts", "export const x = 2;\n");
    const target = commit("change web");

    const { exitCode, output } = prePush(pushLine(target), "upstream", "git@example.com:ren-football.git");

    expect(output).toContain("affected services: web");
    expect(exitCode).toBe(0);
  });

  it("runs the target-independent checks once when several branches are pushed", () => {
    const base = commit("base");
    write("web/app.ts", "export const x = 2;\n");
    const first = commit("change web");
    write("web/app.ts", "export const x = 3;\n");
    const second = commit("change web again");

    const { exitCode, output } = prePush(pushLine(first) + pushLine(second), "--base", base);

    expect(output.match(/^ran scripts test:unit$/gm)).toHaveLength(1);
    expect(output.match(/^ran web test:unit$/gm)).toHaveLength(1);
    expect(exitCode).toBe(0);
  });

  it("ignores pushed tags", () => {
    const base = commit("base");
    write("services/scouting/app.py", "x = 2\n");
    const target = commit("change scouting");

    const { exitCode, output } = prePush(`refs/tags/v0.1.0 ${target} refs/tags/v0.1.0 ${ZERO}\n`, "--base", base);

    expect(output).not.toContain("ran ");
    expect(exitCode).toBe(0);
  });

  it("rejects unknown arguments", () => {
    commit("base");

    const { exitCode, output } = prePush("", "--verbose");

    expect(output).toContain("usage: pre-push");
    expect(exitCode).toBe(1);
  });
});
