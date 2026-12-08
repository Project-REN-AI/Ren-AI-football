// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { copyFileSync, mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { afterEach, describe, expect, it } from "vitest";

const web = fileURLToPath(new URL("..", import.meta.url));
const fixtures: string[] = [];

afterEach(() => {
  for (const fixture of fixtures.splice(0)) rmSync(fixture, { recursive: true, force: true });
});

interface Diagnostic {
  readonly filename: string;
  readonly code: string;
  readonly message: string;
  readonly help?: string;
}

function lint(files: Record<string, string>): Diagnostic[] {
  const root = mkdtempSync(join(tmpdir(), "test-code-rules-"));
  fixtures.push(root);
  copyFileSync(join(web, ".oxlintrc.json"), join(root, ".oxlintrc.json"));
  for (const [path, source] of Object.entries(files)) {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), source);
  }
  const run = spawnSync(join(web, "node_modules", ".bin", "oxlint"), ["--format", "json", "."], {
    cwd: root,
    encoding: "utf8",
  });
  const report: { diagnostics: Diagnostic[] } = JSON.parse(run.stdout);
  return report.diagnostics;
}

function restrictions(diagnostics: readonly Diagnostic[], file?: string): string[] {
  return diagnostics
    .filter(({ filename, code }) => (file === undefined || filename === file) && code.includes("no-restricted-"))
    .map(({ message, help }) => `${message} ${help ?? ""}`);
}

describe("web lint rules for test code", () => {
  it.each(["vi.mock", "vi.doMock", "vi.fn", "vi.spyOn"])("rejects %s and points to a Fake", (call) => {
    const diagnostics = lint({
      "src/clock.test.ts": `import { vi } from "vitest";\n\nexport const double = ${call}("./clock");\n`,
    });

    expect(restrictions(diagnostics, "src/clock.test.ts")).toEqual([expect.stringContaining("Fake")]);
  });

  it("rejects importing a spy library around vi", () => {
    const diagnostics = lint({
      "src/clock.test.ts": 'import { fn } from "@vitest/spy";\n\nexport const double = fn();\n',
    });

    expect(restrictions(diagnostics, "src/clock.test.ts")).toEqual([expect.stringContaining("Fake")]);
  });

  it("accepts vi.waitFor", () => {
    const diagnostics = lint({
      "src/clock.test.ts": 'import { vi } from "vitest";\n\nawait vi.waitFor(() => true);\n',
    });

    expect(restrictions(diagnostics)).toEqual([]);
  });

  it("accepts a mock call suppressed on its line with the ADR-0012 pointer", () => {
    const diagnostics = lint({
      "src/stdout.test.ts":
        'import { vi } from "vitest";\n\n' +
        'vi.spyOn(process.stdout, "write"); // oxlint-disable-line no-restricted-properties -- See ADR-0012\n',
    });

    expect(restrictions(diagnostics)).toEqual([]);
  });

  it.each([
    ["a global setTimeout", "await new Promise((resolve) => setTimeout(resolve, 10));\n"],
    ["globalThis.setTimeout", "await new Promise((resolve) => globalThis.setTimeout(resolve, 10));\n"],
    ["the timers promise API", 'import { setTimeout } from "node:timers/promises";\n\nawait setTimeout(10);\n'],
    ["setInterval", "export const tick = setInterval(() => undefined, 10);\n"],
    ["Bun.sleep", "await Bun.sleep(10);\n"],
  ])("rejects waiting with %s in test code and points to polling with a deadline", (_, source) => {
    const diagnostics = lint({
      "src/testing/wait.ts": source,
      "src/wait.test.ts": source,
      "acceptance/steps.ts": source,
    });

    for (const file of ["src/testing/wait.ts", "src/wait.test.ts", "acceptance/steps.ts"]) {
      expect(restrictions(diagnostics, file)).toEqual([expect.stringContaining("vi.waitFor")]);
    }
  });

  it("leaves setTimeout to production code", () => {
    const diagnostics = lint({ "src/retry.ts": "export const later = () => setTimeout(() => undefined, 10);\n" });

    expect(restrictions(diagnostics)).toEqual([]);
  });

  it.each([["testcontainers"], ["@testcontainers/postgresql"]])(
    "rejects %s outside integration tests and names the integration suffix",
    (module) => {
      const source = `import * as containers from "${module}";\n\nexport default containers;\n`;
      const diagnostics = lint({ "src/db.ts": source, "src/db.test.ts": source, "src/testing/db.ts": source });

      for (const file of ["src/db.ts", "src/db.test.ts", "src/testing/db.ts"]) {
        expect(restrictions(diagnostics, file)).toEqual([expect.stringContaining(".integration.test.ts")]);
      }
    },
  );

  it("accepts Testcontainers in an integration test, where mocks and sleeps stay banned", () => {
    const diagnostics = lint({
      "src/db.integration.test.ts":
        'import { GenericContainer } from "@testcontainers/postgresql";\nimport { vi } from "vitest";\n\n' +
        "export const container = GenericContainer;\nexport const spy = vi.fn();\n" +
        "await new Promise((resolve) => setTimeout(resolve, 10));\n",
    });

    const found = restrictions(diagnostics, "src/db.integration.test.ts");
    expect(found).toHaveLength(2);
    expect(found).toEqual(
      expect.arrayContaining([expect.stringContaining("Fake"), expect.stringContaining("vi.waitFor")]),
    );
  });
});
