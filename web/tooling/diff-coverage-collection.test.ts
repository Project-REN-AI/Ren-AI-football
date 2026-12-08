// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync, symlinkSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { afterAll, beforeAll, describe, expect, it } from "vitest";

const web = fileURLToPath(new URL("..", import.meta.url));
const coverageScript = "test:coverage";

function productionSource(name: string): string {
  return `export function ${name}(): string {\n  return "${name}";\n}\n`;
}

function testCalling(name: string, from: string): string {
  return `import { it, expect } from "vitest";\nimport { ${name} } from "${from}";\n\nit("${name}", () => {\n  expect(${name}()).toBe("${name}");\n});\n`;
}

const fixture: Record<string, string> = {
  "src/domain/by-unit.ts": productionSource("byUnit"),
  "src/domain/by-unit.test.ts": testCalling("byUnit", "./by-unit"),
  "src/app/by-component.tsx": productionSource("ByComponent"),
  "src/app/by-component.test.tsx": testCalling("ByComponent", "./by-component"),
  "src/adapters/by-integration.ts": productionSource("byIntegration"),
  "src/adapters/by-integration.integration.test.ts": testCalling("byIntegration", "./by-integration"),
  "architecture/by-architecture.ts": productionSource("byArchitecture"),
  "architecture/by-architecture.architecture.test.ts": testCalling("byArchitecture", "./by-architecture"),
  "src/domain/by-acceptance.ts": productionSource("byAcceptance"),
  "acceptance/steps.ts": `import { expect } from "vitest";\n\nif (expect.getState().testPath?.endsWith(".feature")) {\n  await import("./reach.steps");\n}\n`,
  "acceptance/reach.steps.ts": `import { Then } from "quickpickle";\nimport { expect } from "vitest";\nimport { byAcceptance } from "../src/domain/by-acceptance";\n\nThen("the scenario reaches production code", () => {\n  expect(byAcceptance()).toBe("byAcceptance");\n});\n`,
  "acceptance/reach.feature": "Feature: Reach\n\n  Scenario: Reach\n    Then the scenario reaches production code\n",
  "src/domain/untested.ts": productionSource("untested"),
};

let root: string;
let run: ReturnType<typeof spawnSync>;
let lcov: Map<string, number[]>;

function parseLcov(text: string): Map<string, number[]> {
  const files = new Map<string, number[]>();
  let hits: number[] = [];
  for (const line of text.split("\n")) {
    if (line.startsWith("SF:")) {
      hits = [];
      files.set(line.slice("SF:".length), hits);
    } else if (line.startsWith("DA:")) {
      hits.push(Number(line.slice("DA:".length).split(",")[1]));
    }
  }
  return files;
}

function hitsOf(path: string): number[] {
  const entry = [...lcov].find(([file]) => file.endsWith(`/${path}`) || file === path);
  if (!entry) throw new Error(`${path} is not in the LCOV report: ${[...lcov.keys()].join(", ")}`);
  return entry[1];
}

beforeAll(() => {
  root = mkdtempSync(join(tmpdir(), "diff-coverage-collection-"));
  copyFileSync(join(web, "vitest.config.ts"), join(root, "vitest.config.ts"));
  mkdirSync(join(root, "src", "testing"), { recursive: true });
  copyFileSync(join(web, "src", "testing", "test-seed.ts"), join(root, "src", "testing", "test-seed.ts"));
  symlinkSync(join(web, "node_modules"), join(root, "node_modules"));
  for (const [path, source] of Object.entries(fixture)) {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), source);
  }

  const { scripts } = JSON.parse(readFileSync(join(web, "package.json"), "utf8")) as {
    scripts: Record<string, string | undefined>;
  };
  const command = scripts[coverageScript];
  if (!command) throw new Error(`web/package.json has no ${coverageScript} script`);
  const env: NodeJS.ProcessEnv = {
    ...process.env,
    PATH: `${join(web, "node_modules", ".bin")}:${process.env.PATH ?? ""}`,
  };
  for (const name of Object.keys(env)) if (name.startsWith("VITEST")) delete env[name];
  run = spawnSync("sh", ["-c", `${command} --coverage.reportsDirectory=report`], { cwd: root, encoding: "utf8", env });
  lcov = parseLcov(readFileSync(join(root, "report", "lcov.info"), "utf8"));
}, 60_000);

afterAll(() => {
  rmSync(root, { recursive: true, force: true });
});

describe("web Diff Coverage collection", () => {
  it("exits cleanly after one pass over every test project", () => {
    expect(run).toMatchObject({ status: 0 });
  });

  it.each([
    "src/domain/by-unit.ts",
    "src/app/by-component.tsx",
    "src/adapters/by-integration.ts",
    "architecture/by-architecture.ts",
    "src/domain/by-acceptance.ts",
  ])("sums the lines %s executes into one LCOV report", (path) => {
    expect(hitsOf(path).every((hits) => hits > 0)).toBe(true);
  });

  it("reports production code no test imports, with every line uncovered", () => {
    const hits = hitsOf("src/domain/untested.ts");

    expect(hits.length).toBeGreaterThan(0);
    expect(hits.every((count) => count === 0)).toBe(true);
  });
});
