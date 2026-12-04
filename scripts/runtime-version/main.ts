// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { existsSync, readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";

const SERVICE_ROOTS = ["services", "web"];
const DEPENDABOT_PATH = ".github/dependabot.yml";
const MAJOR = "version-update:semver-major";
const MINOR = "version-update:semver-minor";

interface Runtime {
  readonly name: string;
  readonly image: string;
  readonly lineLength: 1 | 2;
  readonly ignoredUpdateTypes: readonly string[];
  readonly declarationFile: string;
  readonly readDeclared: (source: string) => string | undefined;
  readonly missingDeclaration: string;
}

const RUNTIMES: Readonly<Record<string, Runtime>> = {
  python: {
    name: "python",
    image: "python",
    lineLength: 2,
    ignoredUpdateTypes: [MAJOR, MINOR],
    declarationFile: ".python-version",
    readDeclared: (source) => source.trim().match(/^\d+\.\d+/)?.[0],
    missingDeclaration: "no Python version",
  },
  java: {
    name: "java",
    image: "eclipse-temurin",
    lineLength: 1,
    ignoredUpdateTypes: [MAJOR],
    declarationFile: "pom.xml",
    readDeclared: (source) => source.match(/<java\.version>\s*(\d+)\s*<\/java\.version>/)?.[1],
    missingDeclaration: "no java.version",
  },
  go: {
    name: "go",
    image: "golang",
    lineLength: 2,
    ignoredUpdateTypes: [MAJOR, MINOR],
    declarationFile: "go.mod",
    readDeclared: (source) => source.match(/^go\s+(\d+\.\d+)/m)?.[1],
    missingDeclaration: "no go directive",
  },
  typescript: {
    name: "node",
    image: "node",
    lineLength: 1,
    ignoredUpdateTypes: [MAJOR],
    declarationFile: "package.json",
    readDeclared: readEnginesNodeMajor,
    missingDeclaration: "no engines.node",
  },
};

interface Service {
  readonly directory: string;
  readonly runtime: Runtime;
}

interface ServiceResult {
  readonly service: Service;
  readonly declared: string | undefined;
  readonly failures: readonly string[];
}

interface ImageReference {
  readonly line: number;
  readonly reference: string;
  readonly image: string;
  readonly version: string;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function readEnginesNodeMajor(source: string): string | undefined {
  if (source.trim() === "") return undefined;
  const manifest: unknown = JSON.parse(source);
  const engines = isRecord(manifest) ? manifest["engines"] : undefined;
  const node = isRecord(engines) ? engines["node"] : undefined;
  return typeof node === "string" ? node.match(/\d+/)?.[0] : undefined;
}

function serviceDirectories(repository: string): string[] {
  return SERVICE_ROOTS.flatMap((root) => {
    if (existsSync(join(repository, root, "service.json"))) return [root];
    if (!existsSync(join(repository, root))) return [];
    return readdirSync(join(repository, root), { withFileTypes: true })
      .filter((entry) => entry.isDirectory() && existsSync(join(repository, root, entry.name, "service.json")))
      .map((entry) => `${root}/${entry.name}`);
  }).toSorted();
}

function readService(repository: string, directory: string): Service | undefined {
  const manifest: unknown = JSON.parse(readFileSync(join(repository, directory, "service.json"), "utf8"));
  const language = isRecord(manifest) ? manifest["language"] : undefined;
  const runtime = typeof language === "string" ? RUNTIMES[language] : undefined;
  return runtime === undefined ? undefined : { directory, runtime };
}

function imageReferences(dockerfile: string): ImageReference[] {
  return dockerfile.split("\n").flatMap((text, index) => {
    const reference = text.match(/^\s*FROM\s+(?:--\S+\s+)*([^\s@]+)/i)?.[1];
    if (reference === undefined) return [];
    const name = reference.replace(/^docker\.io\/(?:library\/)?/, "");
    const tagSeparator = name.lastIndexOf(":");
    const hasTag = tagSeparator > name.lastIndexOf("/");
    const image = hasTag ? name.slice(0, tagSeparator) : name;
    const tag = hasTag ? name.slice(tagSeparator + 1) : "";
    return [{ line: index + 1, reference, image, version: tag.match(/^\d+(?:\.\d+)*/)?.[0] ?? "" }];
  });
}

function runtimeLine(version: string, length: number): string {
  return version.split(".").slice(0, length).join(".");
}

function checkDockerfile(repository: string, { directory, runtime }: Service): Omit<ServiceResult, "service"> {
  const dockerfilePath = `${directory}/Dockerfile`;
  const declarationPath = `${directory}/${runtime.declarationFile}`;
  const declarationSource = existsSync(join(repository, declarationPath))
    ? readFileSync(join(repository, declarationPath), "utf8")
    : "";
  const declared = runtime.readDeclared(declarationSource);
  if (declared === undefined) return { declared, failures: [`${declarationPath}: ${runtime.missingDeclaration}`] };

  const images = imageReferences(readFileSync(join(repository, dockerfilePath), "utf8")).filter(
    ({ image }) => image === runtime.image,
  );
  if (images.length === 0) return { declared, failures: [`${dockerfilePath}: no ${runtime.image} image`] };
  const failures = images
    .map(({ line, reference, version }) => ({ line, reference, used: runtimeLine(version, runtime.lineLength) }))
    .filter(({ used }) => used !== declared)
    .map(
      ({ line, reference, used }) =>
        `${dockerfilePath}:${line}: ${reference} is ${runtime.name} ${used || "untagged"}, ${declarationPath} declares ${declared}`,
    );
  return { declared, failures };
}

function dockerUpdates(repository: string): unknown[] {
  const path = join(repository, DEPENDABOT_PATH);
  const config: unknown = existsSync(path) ? Bun.YAML.parse(readFileSync(path, "utf8")) : undefined;
  const updates = isRecord(config) ? config["updates"] : undefined;
  return Array.isArray(updates)
    ? updates.filter((update) => isRecord(update) && update["package-ecosystem"] === "docker")
    : [];
}

function covers(update: unknown, directory: string): boolean {
  if (!isRecord(update)) return false;
  const directories = Array.isArray(update["directories"]) ? update["directories"] : [update["directory"]];
  return directories.includes(`/${directory}`);
}

function ignoredUpdateTypes(update: unknown, image: string): string[] {
  const ignore = isRecord(update) && Array.isArray(update["ignore"]) ? update["ignore"] : [];
  return ignore
    .filter((rule) => isRecord(rule) && rule["dependency-name"] === image)
    .flatMap((rule) => (isRecord(rule) && Array.isArray(rule["update-types"]) ? rule["update-types"] : []))
    .map(String);
}

function checkDependabot(updates: readonly unknown[], { directory, runtime }: Service): string[] {
  const update = updates.find((candidate) => covers(candidate, directory));
  if (update === undefined) return [`${DEPENDABOT_PATH}: no docker update for /${directory}`];
  const ignored = ignoredUpdateTypes(update, runtime.image);
  return runtime.ignoredUpdateTypes
    .filter((updateType) => !ignored.includes(updateType))
    .map(
      (updateType) =>
        `${DEPENDABOT_PATH}: docker update for /${directory} does not ignore ${updateType} of ${runtime.image}`,
    );
}

function fail(lines: readonly string[]): never {
  console.log("runtime version: fail");
  for (const line of lines) console.log(`  ${line}`);
  process.exit(1);
}

function check(repository: string): ServiceResult[] {
  const services = serviceDirectories(repository)
    .map((directory) => readService(repository, directory))
    .filter((service): service is Service => service !== undefined)
    .filter(({ directory }) => existsSync(join(repository, directory, "Dockerfile")));
  const updates = dockerUpdates(repository);
  return services.map((service) => {
    const { declared, failures } = checkDockerfile(repository, service);
    return { service, declared, failures: [...failures, ...checkDependabot(updates, service)] };
  });
}

const repository = process.argv[2];
if (repository === undefined) fail(["usage: runtime-version <repository root>"]);

let results: ServiceResult[];
try {
  results = check(repository);
} catch (error) {
  fail([error instanceof Error ? error.message : String(error)]);
}

const failures = results.flatMap(({ failures }) => failures);
if (failures.length > 0) fail(failures);

console.log("runtime version: ok");
for (const { service, declared } of results) {
  console.log(`  ${service.directory}: ${service.runtime.name} ${declared}`);
}
