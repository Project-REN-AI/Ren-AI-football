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
  readonly declarationFile: string;
  readonly readDeclared: (source: string) => string | undefined;
  readonly missingDeclaration: string;
}

const RUNTIMES: Readonly<Record<string, Runtime>> = {
  python: {
    name: "python",
    image: "python",
    lineLength: 2,
    declarationFile: ".python-version",
    readDeclared: (source) => source.trim().match(/^\d+\.\d+/)?.[0],
    missingDeclaration: "no Python version",
  },
  java: {
    name: "java",
    image: "eclipse-temurin",
    lineLength: 1,
    declarationFile: "pom.xml",
    readDeclared: (source) => source.match(/<java\.version>\s*(\d+)\s*<\/java\.version>/)?.[1],
    missingDeclaration: "no java.version",
  },
  go: {
    name: "go",
    image: "golang",
    lineLength: 2,
    declarationFile: "go.mod",
    readDeclared: (source) => source.match(/^go\s+(\d+\.\d+)/m)?.[1],
    missingDeclaration: "no go directive",
  },
  typescript: {
    name: "node",
    image: "node",
    lineLength: 1,
    declarationFile: "package.json",
    readDeclared: readEnginesNodeMajor,
    missingDeclaration: "no engines.node",
  },
};

interface Service {
  readonly directory: string;
  readonly runtime: Runtime;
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
    const [image = "", tag = ""] = reference.replace(/^docker\.io\/(?:library\/)?/, "").split(":");
    return [{ line: index + 1, reference, image, version: tag.match(/^\d+(?:\.\d+)*/)?.[0] ?? "" }];
  });
}

function runtimeLine(version: string, length: number): string {
  return version.split(".").slice(0, length).join(".");
}

function checkDockerfile(repository: string, { directory, runtime }: Service): string[] {
  const dockerfilePath = `${directory}/Dockerfile`;
  const declarationPath = `${directory}/${runtime.declarationFile}`;
  const declarationSource = existsSync(join(repository, declarationPath))
    ? readFileSync(join(repository, declarationPath), "utf8")
    : "";
  const declared = runtime.readDeclared(declarationSource);
  if (declared === undefined) return [`${declarationPath}: ${runtime.missingDeclaration}`];

  const images = imageReferences(readFileSync(join(repository, dockerfilePath), "utf8")).filter(
    ({ image }) => image === runtime.image,
  );
  if (images.length === 0) return [`${dockerfilePath}: no ${runtime.image} image`];
  return images
    .map(({ line, reference, version }) => ({ line, reference, used: runtimeLine(version, runtime.lineLength) }))
    .filter(({ used }) => used !== declared)
    .map(
      ({ line, reference, used }) =>
        `${dockerfilePath}:${line}: ${reference} is ${runtime.name} ${used || "untagged"}, ${declarationPath} declares ${declared}`,
    );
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
  const required = runtime.lineLength === 2 ? [MAJOR, MINOR] : [MAJOR];
  const ignored = ignoredUpdateTypes(update, runtime.image);
  return required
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

const repository = process.argv[2];
if (repository === undefined) fail(["usage: runtime-version <repository root>"]);

const services = serviceDirectories(repository)
  .map((directory) => readService(repository, directory))
  .filter((service): service is Service => service !== undefined)
  .filter(({ directory }) => existsSync(join(repository, directory, "Dockerfile")));
const updates = dockerUpdates(repository);
const failures = services.flatMap((service) => [
  ...checkDockerfile(repository, service),
  ...checkDependabot(updates, service),
]);
if (failures.length > 0) fail(failures);

console.log("runtime version: ok");
for (const { directory, runtime } of services) {
  const declared = runtime.readDeclared(readFileSync(join(repository, directory, runtime.declarationFile), "utf8"));
  console.log(`  ${directory}: ${runtime.name} ${declared}`);
}
