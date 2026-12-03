// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { existsSync, readdirSync, readFileSync } from "node:fs";
import { basename, extname, join, relative, sep } from "node:path";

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
]);

const KEBAB_CASE = "[a-z][a-z0-9]*(?:-[a-z0-9]+)*";
const PROBLEM_CODE_BODY = `(?<domain>${KEBAB_CASE})\\.(?<name>${KEBAB_CASE})`;
const PROBLEM_CODE = new RegExp(`^${PROBLEM_CODE_BODY}$`);
const QUOTED_PROBLEM_CODE = new RegExp(`(["'\`])(?<code>${PROBLEM_CODE_BODY})\\1`, "g");
// See ADR-0008.
const PROBLEM_CODE_DOMAINS: readonly string[] = ["common", "example"];

interface ProblemCodeEntry {
  readonly code: string;
}

interface ProblemCodeUse {
  readonly code: string;
  readonly path: string;
  readonly line: number;
}

interface RegistryCheckInput {
  readonly entries: readonly ProblemCodeEntry[];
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

function parseRegistry(path: string): unknown {
  if (!existsSync(path)) throw new Error(`${REGISTRY_PATH}: not found`);
  try {
    return Bun.YAML.parse(readFileSync(path, "utf8"));
  } catch (error) {
    throw new Error(`${REGISTRY_PATH}: ${error instanceof Error ? error.message : String(error)}`, { cause: error });
  }
}

function readEntries(repository: string): ProblemCodeEntry[] {
  const document = parseRegistry(join(repository, REGISTRY_PATH));
  const codes: unknown = isRecord(document) ? document["codes"] : undefined;
  if (!Array.isArray(codes)) throw new Error(`${REGISTRY_PATH}: no codes list`);
  const defects = codes.flatMap((entry: unknown, index) =>
    entryDefects(entry).map((defect) => `${REGISTRY_PATH} entry ${index + 1}: ${defect}`),
  );
  if (defects.length > 0) throw new Error(defects.join("\n"));
  return codes.map((entry: { code: string }) => ({ code: entry.code }));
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

const RULES: readonly Rule[] = [wellFormed, unique, documented, notOrphan, usedCodesRegistered];

function fail(lines: readonly string[]): never {
  console.log("problem registry: fail");
  for (const line of lines) console.log(`  ${line}`);
  process.exit(1);
}

const repository = process.argv[2];
if (repository === undefined) fail(["usage: problem-registry <repository root>"]);

let input: RegistryCheckInput;
try {
  const entries = readEntries(repository);
  input = {
    entries,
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
