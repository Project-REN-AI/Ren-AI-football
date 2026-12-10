// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { existsSync, readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";

const ECOSYSTEM_BY_LANGUAGE: Readonly<Record<string, string>> = { java: "maven", python: "uv", go: "gomod" };
const MAX_OPEN_PULL_REQUESTS = 5;

interface DependabotUpdate {
  readonly "package-ecosystem": string;
  readonly directory: string;
  readonly schedule?: { readonly interval?: string };
  readonly "open-pull-requests-limit"?: number;
  readonly groups?: Readonly<Record<string, { readonly patterns?: readonly string[] }>>;
}

function services(root: string): { name: string; language: string }[] {
  const dir = join(root, "services");
  if (!existsSync(dir)) return [];
  return readdirSync(dir)
    .filter((name) => existsSync(join(dir, name, "service.json")))
    .map((name) => {
      const manifest = JSON.parse(readFileSync(join(dir, name, "service.json"), "utf8")) as { language: string };
      return { name, language: manifest.language };
    });
}

// See ADR-0007
function dependabotProblems(root: string): string[] {
  const path = join(root, ".github/dependabot.yml");
  const updates = existsSync(path)
    ? ((Bun.YAML.parse(readFileSync(path, "utf8")) as { updates?: DependabotUpdate[] }).updates ?? [])
    : [];
  const problems: string[] = [];
  for (const service of services(root)) {
    const ecosystem = ECOSYSTEM_BY_LANGUAGE[service.language];
    const directory = `/services/${service.name}`;
    if (
      ecosystem !== undefined &&
      !updates.some((u) => u["package-ecosystem"] === ecosystem && u.directory === directory)
    ) {
      problems.push(`dependabot.yml has no ${ecosystem} entry for ${directory}`);
    }
  }
  for (const update of updates) {
    const where = `dependabot.yml ${update["package-ecosystem"]} ${update.directory}`;
    if (update.schedule?.interval !== "weekly") problems.push(`${where}: schedule must be weekly`);
    if ((update["open-pull-requests-limit"] ?? Infinity) > MAX_OPEN_PULL_REQUESTS) {
      problems.push(`${where}: open-pull-requests-limit must be at most ${MAX_OPEN_PULL_REQUESTS}`);
    }
    const groups = Object.values(update.groups ?? {});
    if (!groups.some((group) => group.patterns?.includes("*")))
      problems.push(`${where}: needs one group with pattern "*"`);
  }
  return problems;
}

function sourceFiles(dir: string): string[] {
  if (!existsSync(dir)) return [];
  return readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    if (entry.name === "node_modules" || entry.name === ".next") return [];
    const path = join(dir, entry.name);
    if (entry.isDirectory()) return sourceFiles(path);
    return /\.(ts|tsx)$/.test(entry.name) ? [path] : [];
  });
}

// See ADR-0018
function fontProblems(root: string): string[] {
  return sourceFiles(join(root, "web/src"))
    .filter((path) => readFileSync(path, "utf8").includes("next/font/google"))
    .map((path) => `${path.slice(root.length + 1)}: fonts are self-hosted with next/font/local, not next/font/google`);
}

function filesNamed(dir: string, pattern: RegExp): string[] {
  if (!existsSync(dir)) return [];
  return readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    const path = join(dir, entry.name);
    if (entry.isDirectory()) return filesNamed(path, pattern);
    return pattern.test(entry.name) ? [path] : [];
  });
}

// See ADR-0012
function javaPortsWithoutFakeOrContract(root: string): string[] {
  return services(root)
    .filter((service) => service.language === "java")
    .flatMap((service) => {
      const dir = join(root, "services", service.name);
      const testNames = new Set(filesNamed(join(dir, "src/test"), /\.java$/).map((path) => path.split("/").at(-1)));
      return filesNamed(join(dir, "src/main"), /\.java$/)
        .filter((path) => path.includes("/domain/") && /^public interface /m.test(readFileSync(path, "utf8")))
        .flatMap((path) => {
          const port =
            path
              .split("/")
              .at(-1)
              ?.replace(/\.java$/, "") ?? "";
          return [`Fake${port}.java`, `${port}Contract.java`]
            .filter((name) => !testNames.has(name))
            .map((name) => `services/${service.name}: port ${port} has no ${name} in src/test`);
        });
    });
}

const root = process.argv[2] ?? ".";
const problems = [...dependabotProblems(root), ...fontProblems(root), ...javaPortsWithoutFakeOrContract(root)];
if (problems.length > 0) {
  console.log("repo invariants: violated");
  for (const problem of problems) console.log(`  ${problem}`);
  process.exit(1);
}
console.log("repo invariants: ok");
