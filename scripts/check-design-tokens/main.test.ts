// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));

function git(repository: string, ...args: string[]): void {
  const result = spawnSync("git", ["-C", repository, ...args], { encoding: "utf8" });
  if (result.status !== 0) throw new Error(result.stderr);
}

function checkRepository(
  tracked: Readonly<Record<string, string>>,
  untracked: Readonly<Record<string, string>> = {},
): { exitCode: number | null; output: string } {
  const repository = mkdtempSync(join(tmpdir(), "check-design-tokens-"));
  try {
    git(repository, "init", "--quiet");
    for (const [files, add] of [
      [tracked, true],
      [untracked, false],
    ] as const) {
      for (const [path, content] of Object.entries(files)) {
        mkdirSync(dirname(join(repository, path)), { recursive: true });
        writeFileSync(join(repository, path), content);
        if (add) git(repository, "add", path);
      }
    }
    const result = spawnSync("bun", [CLI, repository], { encoding: "utf8" });
    return { exitCode: result.status, output: result.stdout + result.stderr };
  } finally {
    rmSync(repository, { recursive: true, force: true });
  }
}

describe("check-design-tokens", () => {
  it("passes when colors and sizes come only from token classes", () => {
    const { exitCode, output } = checkRepository({
      "web/src/app/page.tsx":
        'export const Page = () => <h1 className="bg-primary text-primary-foreground h-control" />;\n',
      "web/src/app/globals.css": '@import "./tokens.css";\n* { border-color: var(--color-border); }\n',
    });
    expect(output).toContain("design tokens: no literal color or arbitrary value outside the tokens");
    expect(exitCode).toBe(0);
  });

  it("reports a literal hex color with its file and line", () => {
    const { exitCode, output } = checkRepository({
      "web/src/app/page.tsx": ["export const red = 1;", 'export const style = { color: "#C8102E" };', ""].join("\n"),
    });
    expect(output).toContain(
      "web/src/app/page.tsx:2: literal hex color #C8102E: use a design token from web/src/design/tokens.ts (ADR-0017)",
    );
    expect(exitCode).toBe(1);
  });

  it("reports color functions in CSS and Tailwind arbitrary values and properties", () => {
    const { exitCode, output } = checkRepository({
      "web/src/app/globals.css": "a { color: rgb(0 0 0 / 50%); background: color-mix(in srgb, red, blue); }\n",
      "web/src/components/badge.tsx": 'export const b = "bg-[#fff] text-[13px] [mask-type:luminance]";\n',
    });
    expect(output).toContain("web/src/app/globals.css:1: literal color function rgb(");
    expect(output).toContain("web/src/app/globals.css:1: literal color function color-mix(");
    expect(output).toContain("web/src/components/badge.tsx:1: literal hex color #fff");
    expect(output).toContain("web/src/components/badge.tsx:1: Tailwind arbitrary value bg-[#fff]");
    expect(output).toContain("web/src/components/badge.tsx:1: Tailwind arbitrary value text-[13px]");
    expect(output).toContain("web/src/components/badge.tsx:1: Tailwind arbitrary property [mask-type:luminance]");
    expect(exitCode).toBe(1);
  });

  it("allows the token sources and the design tests", () => {
    const { exitCode } = checkRepository({
      "web/src/design/tokens.ts": 'export const primary = "#c8102e";\n',
      "web/src/app/tokens.css": ":root { --primary: #c8102e; }\n",
      "web/src/design/contrast.test.ts": 'expect(contrastRatio("#000000", "#ffffff")).toBe(21);\n',
    });
    expect(exitCode).toBe(0);
  });

  it("does not mistake issue references, HTML entities, index types or array access for colors", () => {
    const { exitCode } = checkRepository({
      "web/src/domain/notes.ts": [
        "// TODO(#219) see the issue",
        'export const quote = "&#39;";',
        "export type Lookup = { [key: string]: number };",
        "export const second = (list: number[]) => list[1];",
        "",
      ].join("\n"),
    });
    expect(exitCode).toBe(0);
  });

  it("only scans tracked source files under web/src", () => {
    const { exitCode } = checkRepository(
      {
        "web/next.config.ts": 'export const color = "#ffffff";\n',
        "web/src/app/notes.md": "The primary is #c8102e.\n",
        "services/go-example/main.go": 'const color = "#ffffff"\n',
      },
      { "web/src/app/draft.tsx": 'export const color = "#ffffff";\n' },
    );
    expect(exitCode).toBe(0);
  });

  it("fails with usage without exactly one repository", () => {
    const result = spawnSync("bun", [CLI], { encoding: "utf8" });
    expect(result.stderr).toContain("usage: check-design-tokens <repository>");
    expect(result.status).toBe(2);
  });

  it("fails when the path is not a git repository", () => {
    const directory = mkdtempSync(join(tmpdir(), "check-design-tokens-plain-"));
    try {
      const result = spawnSync("bun", [CLI, directory], { encoding: "utf8" });
      expect(result.stderr).toContain("git ls-files failed");
      expect(result.status).toBe(1);
    } finally {
      rmSync(directory, { recursive: true, force: true });
    }
  });
});
