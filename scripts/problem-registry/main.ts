// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { existsSync, readdirSync, readFileSync } from "node:fs";
import { basename, extname, join, relative, sep } from "node:path";
import { parseArgs } from "node:util";

const REGISTRY_PATH = "contracts/problem/codes.yaml";
const PAGES_PATH = "docs/problems";
const SOURCE_ROOTS = ["services", "web"];
const SOURCE_EXTENSIONS: readonly string[] = [".go", ".py", ".java", ".ts", ".tsx"];
const SKIPPED_DIRECTORIES: ReadonlySet<string> = new Set([
  "node_modules",
  "target",
  "vendor",
  "__pycache__",
  "test",
  "tests",
  "testing",
  "__tests__",
  "testdata",
  "e2e",
]);
const TEST_FILE = /(?:_test\.go|^test_.*\.py|_test\.py|^conftest\.py|\.(?:test|spec)\.tsx?)$/;
const FILE_OR_HOST_SUFFIXES: ReadonlySet<string> = new Set([
  ...SOURCE_EXTENSIONS.map((extension) => extension.slice(1)),
  "com",
  "org",
  "net",
  "json",
  "yaml",
  "yml",
  "toml",
  "xml",
  "md",
  "js",
  "mjs",
  "cjs",
  "jsx",
  "css",
  "scss",
  "html",
  "svg",
  "png",
  "jpg",
  "jpeg",
  "gif",
  "webp",
  "ico",
  "txt",
  "sh",
  "env",
  "log",
  "csv",
  "sql",
]);

const KEBAB_CASE = "[a-z][a-z0-9]*(?:-[a-z0-9]+)*";
const PROBLEM_CODE_BODY = `(?<domain>${KEBAB_CASE})\\.(?<name>${KEBAB_CASE})`;
const PROBLEM_CODE = new RegExp(`^${PROBLEM_CODE_BODY}$`);
const QUOTED_PROBLEM_CODE = new RegExp(`(["'\`])(?<code>${PROBLEM_CODE_BODY})\\1`, "g");
// See ADR-0011.
const PROBLEM_CODE_DOMAINS: readonly string[] = [
  "common",
  "example",
  "foundation",
  "observability",
  "testing",
  "catalog",
  "ingestion",
  "live",
  "xg",
  "style",
  "search",
  "rag",
  "analytics",
  "agent",
  "security",
  "resilience",
  "platform",
  "formal",
  "bonus",
  "cloud",
];

interface ProblemCodeEntry {
  readonly code: string;
  readonly status: number;
}

interface BaseRegistry {
  readonly ref: string;
  readonly entries: readonly ProblemCodeEntry[];
}

interface ProblemCodeUse {
  readonly code: string;
  readonly path: string;
  readonly line: number;
}

interface RegistryCheckInput {
  readonly entries: readonly ProblemCodeEntry[];
  readonly base: BaseRegistry | undefined;
  readonly registeredCodes: ReadonlySet<string>;
  readonly documentedCodes: readonly string[];
  readonly usedCodes: readonly ProblemCodeUse[];
}

type Rule = (input: RegistryCheckInput) => string[];

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isErrorStatus(status: unknown): boolean {
  return typeof status === "number" && Number.isInteger(status) && status >= 400 && status <= 599;
}

function entryDefects(entry: unknown): string[] {
  const { code, status, title, deprecated } = isRecord(entry) ? entry : {};
  return [
    ...(typeof code === "string" ? [] : ["code is not a string"]),
    ...(isErrorStatus(status) ? [] : ["status is not an integer from 400 to 599"]),
    ...(typeof title === "string" && title.length > 0 ? [] : ["title is not a non-empty string"]),
    ...(deprecated === undefined || typeof deprecated === "boolean" ? [] : ["deprecated is not a boolean"]),
  ];
}

function parseEntries(source: string, label: string): ProblemCodeEntry[] {
  let document: unknown;
  try {
    document = Bun.YAML.parse(source);
  } catch (error) {
    throw new Error(`${label}: ${error instanceof Error ? error.message : String(error)}`, { cause: error });
  }
  const codes: unknown = isRecord(document) ? document["codes"] : undefined;
  if (!Array.isArray(codes)) throw new Error(`${label}: no codes list`);
  const defects = codes.flatMap((entry: unknown, index) =>
    entryDefects(entry).map((defect) => `${label} entry ${index + 1}: ${defect}`),
  );
  if (defects.length > 0) throw new Error(defects.join("\n"));
  return codes.map(({ code, status }: ProblemCodeEntry) => ({ code, status }));
}

function readEntries(repository: string): ProblemCodeEntry[] {
  const path = join(repository, REGISTRY_PATH);
  if (!existsSync(path)) throw new Error(`${REGISTRY_PATH}: not found`);
  return parseEntries(readFileSync(path, "utf8"), REGISTRY_PATH);
}

function git(repository: string, ...args: string[]): { ok: boolean; stdout: string } {
  const result = spawnSync("git", ["-C", repository, ...args], { encoding: "utf8" });
  return { ok: result.status === 0, stdout: result.stdout };
}

function readBaseRegistry(repository: string, ref: string): BaseRegistry | undefined {
  if (!git(repository, "rev-parse", "--verify", "--quiet", `${ref}^{commit}`).ok) {
    throw new Error(`base ${ref}: not a commit`);
  }
  const forkPoint = git(repository, "merge-base", ref, "HEAD");
  if (!forkPoint.ok) throw new Error(`base ${ref}: no common ancestor with HEAD`);
  const object = `${forkPoint.stdout.trim()}:${REGISTRY_PATH}`;
  if (!git(repository, "cat-file", "-e", object).ok) return undefined;
  const { ok, stdout } = git(repository, "show", object);
  if (!ok) throw new Error(`${ref}:${REGISTRY_PATH}: unreadable`);
  return { ref, entries: parseEntries(stdout, `${ref}:${REGISTRY_PATH}`) };
}

function pagePath(code: string): string {
  return `${PAGES_PATH}/${code}.md`;
}

function readDocumentedCodes(repository: string): string[] {
  const directory = join(repository, PAGES_PATH);
  if (!existsSync(directory)) return [];
  return readdirSync(directory)
    .filter((name) => name.endsWith(".md"))
    .map((name) => basename(name, ".md"))
    .toSorted();
}

function sourceFiles(directory: string): string[] {
  if (!existsSync(directory)) return [];
  return readdirSync(directory, { withFileTypes: true }).flatMap((dirent) => {
    const path = join(directory, dirent.name);
    if (dirent.isDirectory()) {
      return dirent.name.startsWith(".") || SKIPPED_DIRECTORIES.has(dirent.name) ? [] : sourceFiles(path);
    }
    return dirent.isFile() && SOURCE_EXTENSIONS.includes(extname(dirent.name)) && !TEST_FILE.test(dirent.name)
      ? [path]
      : [];
  });
}

function isKnownDomainCode({ domain = "", name = "" }: Record<string, string | undefined>): boolean {
  return PROBLEM_CODE_DOMAINS.includes(domain) && !FILE_OR_HOST_SUFFIXES.has(name);
}

function problemCodeUses(repository: string, file: string): ProblemCodeUse[] {
  const path = relative(repository, file).split(sep).join("/");
  return readFileSync(file, "utf8")
    .split("\n")
    .flatMap((text, index) =>
      [...text.matchAll(QUOTED_PROBLEM_CODE)]
        .map(({ groups = {} }) => groups)
        .filter(isKnownDomainCode)
        .map(({ code = "" }) => ({ code, path, line: index + 1 })),
    );
}

function readUsedCodes(repository: string): ProblemCodeUse[] {
  return SOURCE_ROOTS.flatMap((root) => sourceFiles(join(repository, root)))
    .toSorted()
    .flatMap((file) => problemCodeUses(repository, file));
}

function wellFormed({ registeredCodes }: RegistryCheckInput): string[] {
  return [...registeredCodes].flatMap((code) => {
    const domain = PROBLEM_CODE.exec(code)?.groups?.["domain"];
    if (domain === undefined) return [`code ${code}: not <domain>.<kebab-case>`];
    if (PROBLEM_CODE_DOMAINS.includes(domain)) return [];
    return [`code ${code}: prefix ${domain} is not one of ${PROBLEM_CODE_DOMAINS.join(", ")}`];
  });
}

function unique({ entries }: RegistryCheckInput): string[] {
  return [...Map.groupBy(entries, ({ code }) => code)]
    .filter(([, registered]) => registered.length > 1)
    .map(([code, registered]) => `code ${code}: registered ${registered.length} times`);
}

function documented({ registeredCodes, documentedCodes }: RegistryCheckInput): string[] {
  return [...registeredCodes]
    .filter((code) => !documentedCodes.includes(code))
    .map((code) => `code ${code}: no page ${pagePath(code)}`);
}

function notOrphan({ registeredCodes, documentedCodes }: RegistryCheckInput): string[] {
  return documentedCodes
    .filter((code) => !registeredCodes.has(code))
    .map((code) => `page ${pagePath(code)}: no code ${code} in ${REGISTRY_PATH}`);
}

function usedCodesRegistered({ registeredCodes, usedCodes }: RegistryCheckInput): string[] {
  return usedCodes
    .filter(({ code }) => !registeredCodes.has(code))
    .map(({ code, path, line }) => `${path}:${line}: code ${code} is not in ${REGISTRY_PATH}`);
}

// See ADR-0008.
function stable({ entries, base }: RegistryCheckInput): string[] {
  if (base === undefined) return [];
  const statuses = new Map(entries.map(({ code, status }) => [code, status]));
  return base.entries.flatMap(({ code, status }) => {
    const current = statuses.get(code);
    if (current === undefined) return [`code ${code}: removed since ${base.ref}; mark it deprecated: true instead`];
    if (current !== status) return [`code ${code}: status changed from ${status} to ${current} since ${base.ref}`];
    return [];
  });
}

const RULES: readonly Rule[] = [wellFormed, unique, documented, notOrphan, stable, usedCodesRegistered];

function fail(lines: readonly string[]): never {
  console.log("problem registry: fail");
  for (const line of lines) console.log(`  ${line}`);
  process.exit(1);
}

const USAGE = "usage: problem-registry <repository root> [--base <ref>]";

function parseCommandLine(): { repository: string; base: string | undefined } {
  let parsed;
  try {
    parsed = parseArgs({ options: { base: { type: "string" } }, allowPositionals: true });
  } catch {
    fail([USAGE]);
  }
  const [repository, ...extra] = parsed.positionals;
  const { base } = parsed.values;
  if (repository === undefined || extra.length > 0 || base === "") fail([USAGE]);
  return { repository, base };
}

const { repository, base } = parseCommandLine();

let input: RegistryCheckInput;
try {
  const entries = readEntries(repository);
  input = {
    entries,
    base: base === undefined ? undefined : readBaseRegistry(repository, base),
    registeredCodes: new Set(entries.map(({ code }) => code)),
    documentedCodes: readDocumentedCodes(repository),
    usedCodes: readUsedCodes(repository),
  };
} catch (error) {
  fail((error instanceof Error ? error.message : String(error)).split("\n"));
}

const failures = RULES.flatMap((rule) => rule(input));
if (failures.length > 0) fail(failures);

console.log(`problem registry: ok (${input.entries.length} codes)`);
