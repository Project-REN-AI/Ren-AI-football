// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync, symlinkSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { afterAll, beforeAll, describe, expect, it } from "vitest";

const web = fileURLToPath(new URL("..", import.meta.url));

const steps = `import { Given, Then } from "quickpickle";

Given("a visitor named {string}", (world, name: string) => {
  world.visitor = name;
});

Then("the visitor is {string}", (world, name: string) => {
  if (world.visitor !== name) throw new Error(\`expected \${name}, got \${world.visitor}\`);
});
`;

const feature = `Feature: Greeting

  Scenario: Known visitor
    Given a visitor named "Ana"
    Then the visitor is "Ana"

  @pending @issue-1
  Scenario: Scenario still waiting for its ticket
    Given a visitor named "Ana"
    Then the visitor is "Bia"
`;

let root: string;

beforeAll(() => {
  root = mkdtempSync(join(tmpdir(), "acceptance-runner-"));
  copyFileSync(join(web, "vitest.config.ts"), join(root, "vitest.config.ts"));
  mkdirSync(join(root, "src", "testing"), { recursive: true });
  copyFileSync(join(web, "src", "testing", "test-seed.ts"), join(root, "src", "testing", "test-seed.ts"));
  symlinkSync(join(web, "node_modules"), join(root, "node_modules"));
  for (const [path, source] of Object.entries({
    "acceptance/steps.ts": steps,
    "acceptance/greeting.feature": feature,
    "src/domain/scoreboard.test.ts": 'import { it } from "vitest";\n\nit("runs", () => undefined);\n',
  })) {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), source);
  }
});

afterAll(() => {
  rmSync(root, { recursive: true, force: true });
});

interface Report {
  readonly testResults: { readonly assertionResults: { readonly title: string; readonly status: string }[] }[];
}

function runUnit(): { readonly status: number | null; readonly scenarios: Record<string, string> } {
  const run = spawnSync(
    join(web, "node_modules", ".bin", "vitest"),
    ["run", "--project", "unit", "--reporter", "json", "--outputFile", "report.json"],
    {
      cwd: root,
      encoding: "utf8",
    },
  );
  const report: Report = JSON.parse(readFileSync(join(root, "report.json"), "utf8"));
  const results = report.testResults.flatMap(({ assertionResults }) => assertionResults);
  return { status: run.status, scenarios: Object.fromEntries(results.map(({ title, status }) => [title, status])) };
}

describe("web acceptance runner", () => {
  it("runs the scenarios of acceptance/ with their steps and leaves out the Pending Scenarios", () => {
    const { status, scenarios } = runUnit();

    expect(scenarios).toEqual({
      "Scenario: Known visitor": "passed",
      "Scenario: Scenario still waiting for its ticket (@pending @issue-1)": "skipped",
      runs: "passed",
    });
    expect(status).toBe(0);
  });
});
