// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { copyFileSync, mkdirSync, mkdtempSync, rmSync, symlinkSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join, relative } from "node:path";
import { fileURLToPath } from "node:url";
import { afterAll, beforeAll, describe, expect, it } from "vitest";

const web = fileURLToPath(new URL("..", import.meta.url));
const vitest = join(web, "node_modules", ".bin", "vitest");
const testSource = 'import { it } from "vitest";\n\nit("runs", () => undefined);\n';
const featureSource = "Feature: Greeting\n\n  Scenario: Greet\n    When a visitor opens the home page\n";

let root: string;

beforeAll(() => {
  root = mkdtempSync(join(tmpdir(), "test-categories-"));
  copyFileSync(join(web, "vitest.config.ts"), join(root, "vitest.config.ts"));
  mkdirSync(join(root, "src", "testing"), { recursive: true });
  copyFileSync(join(web, "src", "testing", "test-seed.ts"), join(root, "src", "testing", "test-seed.ts"));
  symlinkSync(join(web, "node_modules"), join(root, "node_modules"));
  for (const path of [
    "src/domain/scoreboard.test.ts",
    "src/app/page.test.tsx",
    "src/db/repository.integration.test.ts",
    "architecture/domain-imports.architecture.test.ts",
    "acceptance/greeting.test.ts",
    "acceptance/greeting-store.integration.test.ts",
    "acceptance/greeting.feature",
    "acceptance/greeting-store.integration.feature",
  ]) {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), path.endsWith(".feature") ? featureSource : testSource);
  }
});

afterAll(() => {
  rmSync(root, { recursive: true, force: true });
});

function filesIn(project: string): string[] {
  const run = spawnSync(vitest, ["list", "--filesOnly", "--json", "--project", project], {
    cwd: root,
    encoding: "utf8",
  });
  const listed: { file: string }[] = JSON.parse(run.stdout);
  return listed.map(({ file }) => relative(root, file)).toSorted();
}

function unitExitStatus(path: string, source: string): number | null {
  writeFileSync(join(root, path), source);
  try {
    return spawnSync(vitest, ["run", "--project", "unit*", path], { cwd: root }).status;
  } finally {
    rmSync(join(root, path));
  }
}

function expectsDocument(expected: string): string {
  return `import { expect, it } from "vitest";\n\nit("sees the DOM", () => expect(typeof document).toBe("${expected}"));\n`;
}

describe("web test categories", () => {
  it("puts every test that needs neither Docker nor network, components included, in unit", () => {
    expect(filesIn("unit*")).toEqual([
      "acceptance/greeting.feature",
      "acceptance/greeting.test.ts",
      "src/app/page.test.tsx",
      "src/domain/scoreboard.test.ts",
    ]);
  });

  it("puts the *.integration test and feature files, and only them, in integration", () => {
    expect(filesIn("integration")).toEqual([
      "acceptance/greeting-store.integration.feature",
      "acceptance/greeting-store.integration.test.ts",
      "src/db/repository.integration.test.ts",
    ]);
  });

  it("puts the *.architecture.test.ts files in architecture", () => {
    expect(filesIn("architecture")).toEqual(["architecture/domain-imports.architecture.test.ts"]);
  });

  it("marks the tests under acceptance/ as acceptance on top of their unit or integration category", () => {
    expect(filesIn("acceptance")).toEqual([
      "acceptance/greeting-store.integration.feature",
      "acceptance/greeting-store.integration.test.ts",
      "acceptance/greeting.feature",
      "acceptance/greeting.test.ts",
    ]);
  });

  it("gives the *.test.tsx component tests a DOM, and keeps the *.test.ts in Node", () => {
    expect(unitExitStatus("src/app/dom.test.tsx", expectsDocument("object"))).toBe(0);
    expect(unitExitStatus("src/app/node.test.ts", expectsDocument("undefined"))).toBe(0);
  });
});
