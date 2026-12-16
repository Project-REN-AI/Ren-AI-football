// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { existsSync, readdirSync, readFileSync } from "node:fs";
import { join, relative } from "node:path";
import { LANGUAGES } from "../affected-services/verdict";

const ECOSYSTEM_BY_LANGUAGE: Readonly<Record<string, string>> = { java: "maven", python: "uv", go: "gomod" };
const MAX_OPEN_PULL_REQUESTS = 5;
const ROOT_MARKDOWN: readonly string[] = ["README.md", "CLAUDE.md", "LICENSE.md", "SECURITY.md"];
const CATEGORIES = ["static", "test"] as const;

interface DependabotUpdate {
  readonly "package-ecosystem": string;
  readonly directory?: string;
  readonly directories?: readonly string[];
  readonly schedule?: { readonly interval?: string };
  readonly "open-pull-requests-limit"?: number;
  readonly groups?: Readonly<Record<string, { readonly patterns?: readonly string[] }>>;
}

interface Service {
  readonly path: string;
  readonly language: string;
  readonly dependsOn: readonly string[];
}

type Mapping = Record<string, unknown>;

function isMapping(value: unknown): value is Mapping {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function readText(root: string, path: string): string {
  const absolute = join(root, path);
  return existsSync(absolute) ? readFileSync(absolute, "utf8") : "";
}

function services(root: string): Service[] {
  const dir = join(root, "services");
  const paths = existsSync(dir) ? readdirSync(dir).map((name) => `services/${name}`) : [];
  return [...paths, "web"]
    .filter((path) => existsSync(join(root, path, "service.json")))
    .map((path) => {
      const manifest = JSON.parse(readText(root, `${path}/service.json`)) as Partial<Service>;
      return { path, language: manifest.language ?? "", dependsOn: manifest.dependsOn ?? [] };
    });
}

function directoriesOf(update: DependabotUpdate): readonly string[] {
  return update.directories ?? (update.directory === undefined ? [] : [update.directory]);
}

// See ADR-0007
function dependabotProblems(root: string): string[] {
  const text = readText(root, ".github/dependabot.yml");
  const updates = text === "" ? [] : ((Bun.YAML.parse(text) as { updates?: DependabotUpdate[] }).updates ?? []);
  const covers = (ecosystem: string, directory: string) =>
    updates.some((u) => u["package-ecosystem"] === ecosystem && directoriesOf(u).includes(directory));
  const problems: string[] = [];
  const required: [string, string][] = [
    ["bun", "/"],
    ["github-actions", "/"],
    ...services(root).flatMap(({ path, language }): [string, string][] => {
      const ecosystem = ECOSYSTEM_BY_LANGUAGE[language];
      return ecosystem === undefined || path === "web" ? [] : [[ecosystem, `/${path}`]];
    }),
    ...services(root)
      .filter(({ path }) => existsSync(join(root, path, "Dockerfile")))
      .map(({ path }): [string, string] => ["docker", `/${path}`]),
  ];
  for (const [ecosystem, directory] of required) {
    if (!covers(ecosystem, directory)) problems.push(`dependabot.yml has no ${ecosystem} entry for ${directory}`);
  }
  for (const update of updates) {
    const where = `dependabot.yml ${update["package-ecosystem"]} ${directoriesOf(update).join(",")}`;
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

function filesNamed(dir: string, pattern: RegExp): string[] {
  if (!existsSync(dir)) return [];
  return readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    if (entry.name === "node_modules" || entry.name === ".next" || entry.name === "target") return [];
    const path = join(dir, entry.name);
    if (entry.isDirectory()) return filesNamed(path, pattern);
    return pattern.test(entry.name) ? [path] : [];
  });
}

// See ADR-0018
function fontProblems(root: string): string[] {
  return filesNamed(join(root, "web/src"), /\.(ts|tsx)$/)
    .filter((path) => readFileSync(path, "utf8").includes("next/font/google"))
    .map((path) => `${relative(root, path)}: fonts are self-hosted with next/font/local, not next/font/google`);
}

// See ADR-0012
function javaPortsWithoutFakeOrContract(root: string): string[] {
  return services(root)
    .filter((service) => service.language === "java")
    .flatMap((service) => {
      const dir = join(root, service.path);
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
            .map((name) => `${service.path}: port ${port} has no ${name} in src/test`);
        });
    });
}

// See ADR-0008
function problemContractProblems(root: string): string[] {
  return services(root)
    .filter(({ dependsOn }) => !dependsOn.includes("contracts/problem"))
    .map(({ path }) => `${path}/service.json: dependsOn must list contracts/problem`);
}

// See ADR-0010
function rootMarkdownProblems(root: string): string[] {
  return readdirSync(root)
    .filter((name) => /\.md$/i.test(name) && !ROOT_MARKDOWN.includes(name))
    .map((name) => `${name}: the root keeps only ${ROOT_MARKDOWN.join(", ")} as markdown`);
}

function packageJsonPaths(root: string): string[] {
  const workspaces = (JSON.parse(readText(root, "package.json") || "{}") as { workspaces?: string[] }).workspaces;
  return ["package.json", ...(workspaces ?? []).map((workspace) => `${workspace}/package.json`)].filter((path) =>
    existsSync(join(root, path)),
  );
}

interface PackageJson {
  readonly scripts?: Readonly<Record<string, string>>;
  readonly dependencies?: Readonly<Record<string, string>>;
  readonly devDependencies?: Readonly<Record<string, string>>;
}

function workflowPaths(root: string): string[] {
  return filesNamed(join(root, ".github/workflows"), /\.ya?ml$/).map((path) => relative(root, path));
}

const PRETTIER_OR_TSC = /(?:^|[\s;&|"'`(])(prettier|tsc)(?=[\s;&|"'`)]|$)/m;

// See ADR-0003
function bunToolchainProblems(root: string): string[] {
  const problems: string[] = [];
  for (const path of packageJsonPaths(root)) {
    const manifest = JSON.parse(readText(root, path)) as PackageJson;
    for (const dependency of ["prettier", "tsx"]) {
      if (manifest.dependencies?.[dependency] ?? manifest.devDependencies?.[dependency]) {
        problems.push(`${path}: depends on ${dependency}; bun fmt formats, bun check checks types and bun runs .ts`);
      }
    }
    for (const [name, command] of Object.entries(manifest.scripts ?? {})) {
      const tool = PRETTIER_OR_TSC.exec(command)?.[1];
      if (tool) problems.push(`${path} script ${name}: runs ${tool}; use bun fmt and bun check`);
    }
  }
  for (const path of workflowPaths(root)) {
    const tool = PRETTIER_OR_TSC.exec(readText(root, path))?.[1];
    if (tool) problems.push(`${path}: runs ${tool}; use bun fmt and bun check`);
  }
  return problems;
}

// See ADR-0003
function nodeRuntimeProblems(root: string): string[] {
  const dockerfile = readText(root, "web/Dockerfile");
  if (dockerfile === "") return [];
  const runtime = dockerfile.split(/^FROM\s+/m).at(-1) ?? "";
  const image = runtime.split(/\s/)[0] ?? "";
  const major = /^node:(\d+)/.exec(image)?.[1];
  const problems: string[] = [];
  if (major === undefined || Number(major) % 2 !== 0) {
    problems.push(
      `web/Dockerfile: the runtime stage runs ${image}; Next.js runs on a Node LTS image (node:<even major>)`,
    );
  }
  const command = /^(?:CMD|ENTRYPOINT)\s+\[\s*"([^"]+)"/m.exec(runtime)?.[1];
  if (command !== "node") problems.push(`web/Dockerfile: the runtime stage starts ${command ?? "nothing"}, not node`);
  return problems;
}

// See ADR-0006
function languagePathProblems(root: string): string[] {
  const text = readText(root, ".github/workflows/ci.yml");
  if (text === "") return [".github/workflows/ci.yml: missing"];
  const workflow = Bun.YAML.parse(text) as { jobs?: Mapping };
  const job = workflow.jobs?.["service"];
  const steps = isMapping(job) && Array.isArray(job["steps"]) ? job["steps"].filter(isMapping) : [];
  const conditions = steps.map((step) => (typeof step["if"] === "string" ? step["if"] : ""));
  const problems: string[] = [];
  const guard = conditions
    .map((condition) => /!contains\(fromJSON\('(\[[^']*\])'\), matrix\.service\.language\)/.exec(condition)?.[1])
    .find((list) => list !== undefined);
  const guarded = guard === undefined ? [] : (JSON.parse(guard) as string[]);
  if (guarded.toSorted().join() !== [...LANGUAGES].toSorted().join()) {
    problems.push(
      `ci.yml: the service job fails languages outside [${guarded.join(", ")}], but service.json accepts [${LANGUAGES.join(", ")}]`,
    );
  }
  for (const language of LANGUAGES) {
    for (const category of CATEGORIES) {
      const step = `matrix.service.language == '${language}' && matrix.category == '${category}'`;
      if (!conditions.some((condition) => condition.includes(step))) {
        problems.push(`ci.yml: the service job has no ${category} step for ${language} services`);
      }
    }
  }
  return problems;
}

const INSTRUMENTATION: Readonly<Record<string, { readonly file: string; readonly library: string }>> = {
  java: { file: "pom.xml", library: "micrometer-tracing-bridge-otel" },
  python: { file: "pyproject.toml", library: "opentelemetry-instrumentation-fastapi" },
  go: { file: "go.mod", library: "go.opentelemetry.io/contrib/instrumentation/net/http/otelhttp" },
  typescript: { file: "package.json", library: "@vercel/otel" },
};
const AGENT = /-javaagent|opentelemetry-instrument(?![\w-])|auto-instrumentations-node\/register/;

// See ADR-0009
function instrumentationProblems(root: string): string[] {
  const problems: string[] = [];
  for (const { path, language } of services(root)) {
    const expected = INSTRUMENTATION[language];
    if (expected && !readText(root, `${path}/${expected.file}`).includes(expected.library)) {
      problems.push(`${path}/${expected.file}: instruments with ${expected.library}, the library of ${language}`);
    }
    for (const file of ["Dockerfile", "pom.xml", "pyproject.toml", "package.json"]) {
      const agent = AGENT.exec(readText(root, `${path}/${file}`))?.[0];
      if (agent) problems.push(`${path}/${file}: starts the agent ${agent}; instrument with the library instead`);
    }
  }
  const agent = AGENT.exec(readText(root, "compose.yaml"))?.[0];
  if (agent) problems.push(`compose.yaml: starts the agent ${agent}; instrument with the library instead`);
  return problems;
}

const NAME_FILTERS: readonly RegExp[] = [
  /\bgo test\b[^\n]*\s-(?:run|skip)\b/,
  /\bpytest\b[^\n]*\s-k\b/,
  /\bvitest\b[^\n]*\s(?:-t|--testNamePattern)\b/,
  /-Dtest=/,
  /["'](?:-run|-skip|-k|-t|--testNamePattern)["']/,
];

// See ADR-0015
function testNameFilterProblems(root: string): string[] {
  const commands = [
    ...workflowPaths(root).map((path): [string, string] => [path, readText(root, path)]),
    ...packageJsonPaths(root).flatMap((path): [string, string][] =>
      Object.entries((JSON.parse(readText(root, path)) as PackageJson).scripts ?? {}).map(([name, command]) => [
        `${path} script ${name}`,
        command,
      ]),
    ),
    ["scripts/pre-push/main.ts", readText(root, "scripts/pre-push/main.ts")] as [string, string],
  ];
  return commands.flatMap(([where, text]) => {
    const filter = NAME_FILTERS.map((pattern) => pattern.exec(text)?.[0]).find((match) => match !== undefined);
    return filter === undefined ? [] : [`${where}: selects tests by name (${filter.trim()}); select them by category`];
  });
}

const CATALOG_API = "contracts/catalog/openapi.yaml";
const EXTERNAL_REFERENCE = /external|provider|reference/i;
const IMAGE = /(?<!\p{L})(?:crest|emblem|photo|logo(?!ut))|(?:Crest|Emblem|Photo|Logo(?!ut))|CREST|EMBLEM|PHOTO|LOGO/u;

function schemaName(ref: unknown): string | undefined {
  return typeof ref === "string" ? /^#\/components\/schemas\/(.+)$/.exec(ref)?.[1] : undefined;
}

function referencedSchemas(node: unknown, schemas: Mapping, found: Set<string>): void {
  if (Array.isArray(node)) {
    for (const item of node) referencedSchemas(item, schemas, found);
    return;
  }
  if (!isMapping(node)) return;
  const name = schemaName(node["$ref"]);
  if (name !== undefined && !found.has(name)) {
    found.add(name);
    referencedSchemas(schemas[name], schemas, found);
  }
  for (const value of Object.values(node)) referencedSchemas(value, schemas, found);
}

function catalogApi(root: string): { paths: Mapping; schemas: Mapping } | undefined {
  const text = readText(root, CATALOG_API);
  if (text === "") return undefined;
  const api = Bun.YAML.parse(text) as { paths?: Mapping; components?: { schemas?: Mapping } };
  return { paths: api.paths ?? {}, schemas: api.components?.schemas ?? {} };
}

// See ADR-0020
function externalReferenceProblems(root: string): string[] {
  const api = catalogApi(root);
  if (api === undefined) return [];
  const publicOperations = Object.values(api.paths)
    .filter(isMapping)
    .flatMap((path) => Object.values(path).filter(isMapping))
    .filter((operation) => !(Array.isArray(operation["tags"]) && operation["tags"].includes("management")));
  const found = new Set<string>();
  referencedSchemas(
    publicOperations.map((operation) => operation["responses"]),
    api.schemas,
    found,
  );
  return [...found].toSorted().flatMap((name) => {
    const schema = api.schemas[name];
    if (!isMapping(schema) || !isMapping(schema["properties"])) return [];
    const problems = Object.keys(schema["properties"])
      .filter((property) => EXTERNAL_REFERENCE.test(property))
      .map((property) => `${CATALOG_API}: ${name}.${property} puts an External Reference in a public operation`);
    if (schema["additionalProperties"] !== false) {
      problems.push(`${CATALOG_API}: ${name} answers a public operation, so it needs additionalProperties: false`);
    }
    return problems;
  });
}

function withoutComments(text: string): string {
  return text
    .split("\n")
    .filter((line) => !/^\s*(?:\/\/|\/\*|\*|--)/.test(line))
    .join("\n");
}

// See ADR-0021
function imageProblems(root: string): string[] {
  const api = catalogApi(root);
  const properties = Object.entries(api?.schemas ?? {}).flatMap(([name, schema]) =>
    isMapping(schema) && isMapping(schema["properties"])
      ? Object.keys(schema["properties"]).map((property): [string, string] => [`${CATALOG_API} ${name}`, property])
      : [],
  );
  const sources = [
    ...filesNamed(join(root, "services/catalog/src/main"), /\.(java|sql)$/),
    ...["web/src/catalog", "web/src/components/catalog"].flatMap((dir) =>
      filesNamed(join(root, dir), /\.tsx?$/).filter((path) => !/\.test\.tsx?$/.test(path)),
    ),
  ].map((path): [string, string] => [relative(root, path), withoutComments(readFileSync(path, "utf8"))]);
  return [...properties, ...sources].flatMap(([where, text]) => {
    const image = IMAGE.exec(text)?.[0];
    return image === undefined ? [] : [`${where}: keeps or shows a ${image}; the catalog has no logos nor photos`];
  });
}

const INTERNAL_ONLY_SERVICES: readonly string[] = ["ingestion"];

interface ExtendsChain {
  readonly services: readonly Mapping[];
  readonly otherFile: boolean;
}

function extendsChain(composeServices: Mapping, name: string): ExtendsChain {
  const services: Mapping[] = [];
  const seen = new Set<string>();
  let current: string | undefined = name;
  while (current !== undefined && !seen.has(current)) {
    seen.add(current);
    const service: unknown = composeServices[current];
    if (!isMapping(service)) break;
    services.push(service);
    const base = service["extends"];
    if (isMapping(base) && base["file"] !== undefined) return { services, otherFile: true };
    current = typeof base === "string" ? base : isMapping(base) ? String(base["service"]) : undefined;
  }
  return { services, otherFile: false };
}

function internalOnlyPortProblems(root: string): string[] {
  const text = readText(root, "compose.yaml");
  const compose = text === "" ? undefined : Bun.YAML.parse(text);
  const composeServices = isMapping(compose) && isMapping(compose["services"]) ? compose["services"] : {};
  const sets = (name: string, key: string) =>
    extendsChain(composeServices, name).services.some((service) => service[key] !== undefined);
  const joiners = (name: string) =>
    Object.keys(composeServices).filter((other) =>
      extendsChain(composeServices, other).services.some((service) => service["network_mode"] === `service:${name}`),
    );
  return INTERNAL_ONLY_SERVICES.flatMap((name) => {
    if (!isMapping(composeServices[name])) return [];
    const reach = [
      ...(sets(name, "ports") ? [`service ${name} publishes ports`] : []),
      ...(sets(name, "network_mode") ? [`service ${name} sets network_mode`] : []),
      ...(extendsChain(composeServices, name).otherFile ? [`service ${name} extends a service of another file`] : []),
      ...joiners(name).map((other) => `service ${other} shares the network of ${name}`),
    ];
    return reach.map(
      (what) =>
        `compose.yaml: ${what}; its API stays on the internal network, as the StatsBomb terms forbid providing the data to third parties`,
    );
  });
}

const root = process.argv[2] ?? ".";
const problems = [
  ...dependabotProblems(root),
  ...fontProblems(root),
  ...javaPortsWithoutFakeOrContract(root),
  ...problemContractProblems(root),
  ...rootMarkdownProblems(root),
  ...bunToolchainProblems(root),
  ...nodeRuntimeProblems(root),
  ...languagePathProblems(root),
  ...instrumentationProblems(root),
  ...testNameFilterProblems(root),
  ...externalReferenceProblems(root),
  ...imageProblems(root),
  ...internalOnlyPortProblems(root),
];
if (problems.length > 0) {
  console.log("repo invariants: violated");
  for (const problem of problems) console.log(`  ${problem}`);
  process.exit(1);
}
console.log("repo invariants: ok");
