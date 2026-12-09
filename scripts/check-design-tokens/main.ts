// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { join } from "node:path";

const USAGE = "usage: check-design-tokens <repository>";
const SCANNED_ROOT = "web/src/";
const SCANNED_EXTENSIONS = /\.(?:[cm]?[jt]sx?|css)$/;
const TOKEN_SOURCES = new Set(["web/src/design/tokens.ts", "web/src/app/tokens.css"]);
const DESIGN_TESTS = /^web\/src\/design\/[^/]+\.test\.tsx?$/;

interface Rule {
  readonly pattern: RegExp;
  readonly message: string;
}

const RULES: readonly Rule[] = [
  {
    pattern: /(?<![\w&(])#(?:[0-9a-f]{8}|[0-9a-f]{6}|[0-9a-f]{3,4})\b/gi,
    message: "literal hex color",
  },
  {
    pattern: /\b(?:rgba?|hsla?|hwb|lab|lch|oklab|oklch|color-mix)\(/gi,
    message: "literal color function",
  },
  {
    pattern: /\b[a-z][\w-]*-\[[^\]\s]+\]/g,
    message: "Tailwind arbitrary value",
  },
  {
    pattern: /(?<![\w\]])\[[a-z-]+:[^\]\s]+\]/g,
    message: "Tailwind arbitrary property",
  },
];

interface Finding {
  readonly path: string;
  readonly line: number;
  readonly match: string;
  readonly message: string;
}

function trackedFiles(repository: string): string[] {
  const result = spawnSync("git", ["-C", repository, "ls-files", "-z", "--", SCANNED_ROOT], { encoding: "utf8" });
  if (result.status !== 0) throw new Error(`git ls-files failed in ${repository}: ${result.stderr.trim()}`);
  return result.stdout.split("\0").filter((path) => path !== "");
}

function isScanned(path: string): boolean {
  return SCANNED_EXTENSIONS.test(path) && !TOKEN_SOURCES.has(path) && !DESIGN_TESTS.test(path);
}

function findingsIn(path: string, source: string): Finding[] {
  return source
    .split("\n")
    .flatMap((text, index) =>
      RULES.flatMap(({ pattern, message }) =>
        [...text.matchAll(pattern)].map((match) => ({ path, line: index + 1, match: match[0], message })),
      ),
    );
}

function main(args: readonly string[]): number {
  const [repository, ...rest] = args;
  if (repository === undefined || rest.length > 0) {
    console.error(USAGE);
    return 2;
  }
  const findings = trackedFiles(repository)
    .filter(isScanned)
    .flatMap((path) => findingsIn(path, readFileSync(join(repository, path), "utf8")));
  for (const { path, line, match, message } of findings) {
    console.error(`${path}:${line}: ${message} ${match}: use a design token from web/src/design/tokens.ts (ADR-0017)`);
  }
  if (findings.length > 0) return 1;
  console.log("design tokens: no literal color or arbitrary value outside the tokens");
  return 0;
}

try {
  process.exit(main(process.argv.slice(2)));
} catch (error) {
  console.error(error instanceof Error ? error.message : String(error));
  process.exit(1);
}
