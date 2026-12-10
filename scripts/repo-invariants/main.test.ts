// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));

function update(ecosystem: string, directory: string, extra = "") {
  return `  - package-ecosystem: ${ecosystem}
    directory: ${directory}
    schedule:
      interval: weekly
    open-pull-requests-limit: 5
    groups:
      all:
        patterns: ["*"]
${extra}`;
}

function repo(files: Record<string, string>): string {
  const root = mkdtempSync(join(tmpdir(), "repo-invariants-"));
  spawnSync("git", ["init", "-q", root]);
  for (const [path, text] of Object.entries(files)) {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), text);
  }
  return root;
}

function check(files: Record<string, string>) {
  const result = spawnSync("bun", [CLI, repo(files)], { encoding: "utf8" });
  return { exitCode: result.status, output: result.stdout + result.stderr };
}

const BASE = {
  "services/catalog/service.json": '{ "language": "java" }',
  ".github/dependabot.yml": `version: 2\nupdates:\n${update("maven", "/services/catalog")}`,
  "web/src/app/fonts.ts": 'import localFont from "next/font/local";\n',
};

describe("repo invariants CLI", () => {
  it("accepts a repo whose services all have a dependabot entry and whose fonts are local", () => {
    expect(check(BASE)).toMatchObject({ exitCode: 0 });
  });

  it("refuses a service without its dependabot entry", () => {
    const { exitCode, output } = check({ ...BASE, "services/stats/service.json": '{ "language": "python" }' });

    expect(exitCode).toBe(1);
    expect(output).toContain("no uv entry for /services/stats");
  });

  it("refuses a dependabot entry that is not weekly, capped and grouped", () => {
    const yml = `version: 2\nupdates:\n  - package-ecosystem: maven\n    directory: /services/catalog\n    schedule:\n      interval: daily\n    open-pull-requests-limit: 10\n`;
    const { exitCode, output } = check({ ...BASE, ".github/dependabot.yml": yml });

    expect(exitCode).toBe(1);
    expect(output).toContain("schedule must be weekly");
    expect(output).toContain("open-pull-requests-limit must be at most 5");
    expect(output).toContain('needs one group with pattern "*"');
  });

  it("refuses a Java port without its Fake or its contract suite", () => {
    const { exitCode, output } = check({
      ...BASE,
      "services/catalog/src/main/java/x/domain/Clock.java": "package x.domain;\npublic interface Clock {}\n",
      "services/catalog/src/main/java/x/domain/Store.java": "package x.domain;\npublic interface Store {}\n",
      "services/catalog/src/main/java/x/domain/DomainError.java": "public sealed interface DomainError {}\n",
      "services/catalog/src/test/java/x/support/FakeClock.java": "",
      "services/catalog/src/test/java/x/domain/ClockContract.java": "",
      "services/catalog/src/test/java/x/support/FakeStore.java": "",
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("port Store has no StoreContract.java");
    expect(output).not.toContain("Clock has no");
    expect(output).not.toContain("DomainError");
  });

  it("refuses a font loaded from next/font/google", () => {
    const { exitCode, output } = check({
      ...BASE,
      "web/src/app/fonts.ts": 'import { Inter } from "next/font/google";\n',
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("web/src/app/fonts.ts: fonts are self-hosted");
  });
});
