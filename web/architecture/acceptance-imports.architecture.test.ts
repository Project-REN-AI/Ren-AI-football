// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { mkdirSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { findForbiddenAcceptanceImports } from "./acceptance-imports";

function serviceFixture(files: Record<string, string>): string {
  const root = mkdtempSync(join(tmpdir(), "acceptance-imports-"));
  for (const [path, source] of Object.entries(files)) {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), source);
  }
  return join(root, "web");
}

describe("findForbiddenAcceptanceImports", () => {
  it("accepts the startup point, the Fakes, contracts/, acceptance/ itself and packages", () => {
    const web = serviceFixture({
      "web/acceptance/greeting.steps.ts": [
        'import HomePage from "../src/app/page";',
        'import { GET } from "../src/app/api/[[...path]]/route";',
        'import { register } from "../src/instrumentation";',
        'import { FakeClock } from "../src/testing/fake-clock";',
        'import { FakeIssueTracker } from "../src/observability/testing/fake-issue-tracker";',
        'import schema from "../../contracts/problem/schema.json";',
        'import { visitor } from "./support/visitor";',
        'import { Then } from "quickpickle";',
        'import { renderToStaticMarkup } from "react-dom/server";',
        'import { readFileSync } from "node:fs";',
        'import { definePlugin } from "@scope/package/sub/path.js";',
        'export const lazy = () => import("quickpickle");',
      ].join("\n"),
      "web/acceptance/support/visitor.ts": 'export { greet } from "../../src/app/greeting/page";\n',
    });

    expect(findForbiddenAcceptanceImports(web)).toEqual([]);
  });

  it("rejects the domain, the HTTP layer and test support that is not a Fake", () => {
    const web = serviceFixture({
      "web/acceptance/greeting.steps.ts": [
        'import { formatScoreboard } from "../src/domain/scoreboard";',
        'import { problemRoute } from "../src/http/problem-response";',
        'import { problemBody } from "../src/testing/problem-contract";',
      ].join("\n"),
    });

    expect(findForbiddenAcceptanceImports(web)).toEqual([
      { file: "greeting.steps.ts", specifier: "../src/domain/scoreboard" },
      { file: "greeting.steps.ts", specifier: "../src/http/problem-response" },
      { file: "greeting.steps.ts", specifier: "../src/testing/problem-contract" },
    ]);
  });

  it("rejects re-exports, dynamic imports and CommonJS in any TypeScript module flavor, test files included", () => {
    const web = serviceFixture({
      "web/acceptance/support/world.mts": 'export { logger } from "../../src/observability/logger";\n',
      "web/acceptance/support/load.cts":
        'const scoreboard = require("../../src/domain/scoreboard");\nexport = scoreboard;\n',
      "web/acceptance/greeting.test.tsx": 'export const load = () => import("../src/domain/problem");\n',
    });

    expect(findForbiddenAcceptanceImports(web)).toEqual(
      expect.arrayContaining([
        { file: "support/world.mts", specifier: "../../src/observability/logger" },
        { file: "support/load.cts", specifier: "../../src/domain/scoreboard" },
        { file: "greeting.test.tsx", specifier: "../src/domain/problem" },
      ]),
    );
  });

  it("rejects imports whose specifier is not a literal, dynamic or CommonJS", () => {
    const web = serviceFixture({
      "web/acceptance/greeting.steps.ts": [
        'const path = "../src/domain/scoreboard.ts";',
        "export const byVariable = () => import(path);",
        'export const byTemplate = () => import(`../src/${"domain"}/scoreboard.ts`);',
      ].join("\n"),
      "web/acceptance/support/load.cts": 'const path = "../../src/domain/scoreboard";\nexport = require(path);\n',
    });

    expect(findForbiddenAcceptanceImports(web)).toEqual(
      expect.arrayContaining([
        { file: "greeting.steps.ts", specifier: "path" },
        { file: "greeting.steps.ts", specifier: '`../src/${"domain"}/scoreboard.ts`' },
        { file: "support/load.cts", specifier: "path" },
      ]),
    );
    expect(findForbiddenAcceptanceImports(web)).toHaveLength(3);
  });

  it("rejects absolute, file: and subpath-import specifiers", () => {
    const web = serviceFixture({
      "web/acceptance/greeting.steps.ts": [
        'import { formatScoreboard } from "/src/domain/scoreboard";',
        'import { problem } from "file:///web/src/domain/problem.ts";',
        'import { logger } from "#observability/logger";',
      ].join("\n"),
    });

    expect(findForbiddenAcceptanceImports(web)).toEqual([
      { file: "greeting.steps.ts", specifier: "/src/domain/scoreboard" },
      { file: "greeting.steps.ts", specifier: "file:///web/src/domain/problem.ts" },
      { file: "greeting.steps.ts", specifier: "#observability/logger" },
    ]);
  });

  it("reads JavaScript files in acceptance/ too", () => {
    const web = serviceFixture({
      "web/acceptance/support/load.js": 'export { formatScoreboard } from "../../src/domain/scoreboard.ts";\n',
      "web/acceptance/support/view.jsx": 'export { problem } from "../../src/domain/problem";\n',
      "web/acceptance/support/legacy.cjs": 'module.exports = require("../../src/http/problem-response");\n',
    });

    expect(findForbiddenAcceptanceImports(web)).toEqual(
      expect.arrayContaining([
        { file: "support/load.js", specifier: "../../src/domain/scoreboard.ts" },
        { file: "support/view.jsx", specifier: "../../src/domain/problem" },
        { file: "support/legacy.cjs", specifier: "../../src/http/problem-response" },
      ]),
    );
  });

  it("rejects relative imports that leave the service other than into contracts/", () => {
    const web = serviceFixture({
      "web/acceptance/greeting.steps.ts": 'import { greet } from "../../services/python-example/src/greeting";\n',
    });

    expect(findForbiddenAcceptanceImports(web)).toEqual([
      { file: "greeting.steps.ts", specifier: "../../services/python-example/src/greeting" },
    ]);
  });

  it("finds nothing forbidden in the web acceptance tests", () => {
    const web = fileURLToPath(new URL("..", import.meta.url));

    expect(findForbiddenAcceptanceImports(web)).toEqual([]);
  });
});
