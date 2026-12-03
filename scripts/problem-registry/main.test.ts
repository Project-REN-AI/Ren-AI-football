// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));
const REGISTRY = "contracts/problem/codes.yaml";

function pages(...codes: string[]): Record<string, string> {
  return Object.fromEntries(codes.map((code) => [`docs/problems/${code}.md`, `# \`${code}\`\n`]));
}

function registry(...codes: string[]): Record<string, string> {
  const entries = codes.map((code) => `  - code: ${code}\n    status: 404\n    title: Not Found\n`).join("");
  return { [REGISTRY]: `codes:\n${entries}` };
}

function runRegistryCheck(files: Readonly<Record<string, string>>): { exitCode: number | null; output: string } {
  const repository = mkdtempSync(join(tmpdir(), "problem-registry-"));
  try {
    for (const [path, content] of Object.entries(files)) {
      mkdirSync(dirname(join(repository, path)), { recursive: true });
      writeFileSync(join(repository, path), content);
    }
    const result = spawnSync("bun", [CLI, repository], { encoding: "utf8" });
    return { exitCode: result.status, output: result.stdout + result.stderr };
  } finally {
    rmSync(repository, { recursive: true, force: true });
  }
}

describe("problem registry CLI", { timeout: 30_000 }, () => {
  it("passes a registry whose codes are well formed, unique and each documented by one page", () => {
    const { exitCode, output } = runRegistryCheck({
      [REGISTRY]: `codes:
  - code: common.not-found
    status: 404
    title: Not Found
  - code: example.blank-name
    status: 422
    title: Blank Name
    deprecated: true
`,
      ...pages("common.not-found", "example.blank-name"),
    });

    expect(output).toContain("problem registry: ok (2 codes)");
    expect(exitCode).toBe(0);
  });

  it.each([
    ["no domain", "not-found"],
    ["camel case", "common.notFound"],
    ["an underscore", "common.not_found"],
    ["a trailing hyphen", "common.not-found-"],
    ["a doubled hyphen", "common.not--found"],
    ["a leading digit", "common.4xx"],
    ["a third segment", "common.http.not-found"],
  ])("fails a code with %s and names it", (_defect, code) => {
    const { exitCode, output } = runRegistryCheck({ ...registry(code), ...pages(code) });

    expect(output).toContain(`code ${code}: not <domain>.<kebab-case>`);
    expect(exitCode).toBe(1);
  });

  it("fails a well-formed code whose prefix is not a known domain, common or example", () => {
    const { exitCode, output } = runRegistryCheck({
      ...registry("billing.card-declined"),
      ...pages("billing.card-declined"),
    });

    expect(output).toContain("code billing.card-declined: prefix billing is not one of common, example");
    expect(exitCode).toBe(1);
  });

  it("fails a code registered twice, naming it once", () => {
    const { exitCode, output } = runRegistryCheck({
      ...registry("common.not-found", "common.rate-limited", "common.not-found"),
      ...pages("common.not-found", "common.rate-limited"),
    });

    expect(output).toContain("code common.not-found: registered 2 times");
    expect(output.match(/common\.not-found:/g)).toHaveLength(1);
    expect(output).not.toContain("common.rate-limited:");
    expect(exitCode).toBe(1);
  });

  it("fails a code without its page in docs/problems", () => {
    const { exitCode, output } = runRegistryCheck({
      ...registry("common.not-found", "common.rate-limited"),
      ...pages("common.not-found"),
    });

    expect(output).toContain("code common.rate-limited: no page docs/problems/common.rate-limited.md");
    expect(exitCode).toBe(1);
  });

  it("fails a page in docs/problems whose code is not registered", () => {
    const { exitCode, output } = runRegistryCheck({
      ...registry("common.not-found"),
      ...pages("common.not-found", "common.gone"),
    });

    expect(output).toContain("page docs/problems/common.gone.md: no code common.gone in contracts/problem/codes.yaml");
    expect(exitCode).toBe(1);
  });

  it("fails every entry that lacks a string code, an error status, a title or a boolean deprecated", () => {
    const { exitCode, output } = runRegistryCheck({
      [REGISTRY]: `codes:
  - code: 404
    status: 404
    title: Not Found
  - code: common.not-found
    status: 200
    title: ""
    deprecated: maybe
`,
      ...pages("common.not-found"),
    });

    expect(output).toContain("contracts/problem/codes.yaml entry 1: code is not a string");
    expect(output).toContain("contracts/problem/codes.yaml entry 2: status is not an integer from 400 to 599");
    expect(output).toContain("contracts/problem/codes.yaml entry 2: title is not a non-empty string");
    expect(output).toContain("contracts/problem/codes.yaml entry 2: deprecated is not a boolean");
    expect(exitCode).toBe(1);
  });

  it("fails when the registry has no codes list", () => {
    const { exitCode, output } = runRegistryCheck({ [REGISTRY]: "code: common.not-found\n" });

    expect(output).toContain("contracts/problem/codes.yaml: no codes list");
    expect(exitCode).toBe(1);
  });

  it("fails and names the registry when it is missing", () => {
    const { exitCode, output } = runRegistryCheck(pages("common.not-found"));

    expect(output).toContain("contracts/problem/codes.yaml: not found");
    expect(exitCode).toBe(1);
  });
});
