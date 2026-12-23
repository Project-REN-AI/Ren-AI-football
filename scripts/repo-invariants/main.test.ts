// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));

function update(ecosystem: string, directory: string, extra = "") {
  return `  - package-ecosystem: ${ecosystem}
    directory: ${directory}
    schedule:
      interval: weekly
    open-pull-requests-limit: 5
    groups:
      all:
        patterns: ["*"]
${extra}`;
}

function repo(files: Record<string, string>): string {
  const root = mkdtempSync(join(tmpdir(), "repo-invariants-"));
  spawnSync("git", ["init", "-q", root]);
  for (const [path, text] of Object.entries(files)) {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), text);
  }
  return root;
}

function check(files: Record<string, string>) {
  const result = spawnSync("bun", [CLI, repo(files)], { encoding: "utf8" });
  return { exitCode: result.status, output: result.stdout + result.stderr };
}

const LANGUAGES = ["typescript", "java", "python", "go"];

function ciWorkflow(guarded = LANGUAGES, steps = LANGUAGES): string {
  const guard = `      - if: \${{ !contains(fromJSON('${JSON.stringify(guarded)}'), matrix.service.language) }}\n        run: exit 1\n`;
  const languageSteps = steps.flatMap((language) =>
    ["static", "test"].map(
      (category) =>
        `      - if: \${{ matrix.service.language == '${language}' && matrix.category == '${category}' }}\n        run: "true"\n`,
    ),
  );
  return `name: ci\non: pull_request\npermissions: {}\njobs:\n  service:\n    runs-on: ubuntu-latest\n    steps:\n${guard}${languageSteps.join("")}`;
}

const DEPENDABOT = `version: 2\nupdates:\n${update("bun", "/")}${update("github-actions", "/")}${update("maven", "/services/catalog")}`;

const BASE = {
  "services/catalog/service.json": '{ "language": "java", "dependsOn": ["contracts/problem"] }',
  "services/catalog/pom.xml": "<artifactId>micrometer-tracing-bridge-otel</artifactId>\n",
  ".github/dependabot.yml": DEPENDABOT,
  ".github/workflows/ci.yml": ciWorkflow(),
  "web/src/app/fonts.ts": 'import localFont from "next/font/local";\n',
  "README.md": "# fixture\n",
};

describe("repo invariants CLI", () => {
  it("accepts a repo whose services all have a dependabot entry and whose fonts are local", () => {
    expect(check(BASE)).toMatchObject({ exitCode: 0 });
  });

  it("refuses a service without its dependabot entry", () => {
    const { exitCode, output } = check({ ...BASE, "services/stats/service.json": '{ "language": "python" }' });

    expect(exitCode).toBe(1);
    expect(output).toContain("no uv entry for /services/stats");
  });

  it("refuses a dependabot entry that is not weekly, capped and grouped", () => {
    const yml = `${DEPENDABOT}  - package-ecosystem: maven\n    directory: /services/catalog\n    schedule:\n      interval: daily\n    open-pull-requests-limit: 10\n`;
    const { exitCode, output } = check({ ...BASE, ".github/dependabot.yml": yml });

    expect(exitCode).toBe(1);
    expect(output).toContain("schedule must be weekly");
    expect(output).toContain("open-pull-requests-limit must be at most 5");
    expect(output).toContain('needs one group with pattern "*"');
  });

  it("refuses a Java port without its Fake or its contract suite", () => {
    const { exitCode, output } = check({
      ...BASE,
      "services/catalog/src/main/java/x/domain/Clock.java": "package x.domain;\npublic interface Clock {}\n",
      "services/catalog/src/main/java/x/domain/Store.java": "package x.domain;\npublic interface Store {}\n",
      "services/catalog/src/main/java/x/domain/DomainError.java": "public sealed interface DomainError {}\n",
      "services/catalog/src/test/java/x/support/FakeClock.java": "",
      "services/catalog/src/test/java/x/domain/ClockContract.java": "",
      "services/catalog/src/test/java/x/support/FakeStore.java": "",
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("port Store has no StoreContract.java");
    expect(output).not.toContain("Clock has no");
    expect(output).not.toContain("DomainError");
  });

  it("refuses a Go port of the domain without its Fake or its contract suite", () => {
    const { exitCode, output } = check({
      ...BASE,
      "services/live/service.json": '{ "language": "go", "dependsOn": ["contracts/problem"] }',
      "services/live/internal/domain/clock.go": "package domain\n\ntype Clock interface {\n\tNow() string\n}\n",
      "services/live/internal/domain/replay/stores.go":
        "package replay\n\ntype (\n\tReplayStore interface{ Save() }\n\tCache[K any] interface{ Get(K) }\n\treader interface{ Read() }\n)\n",
      "services/live/internal/domain/clock_test.go": "package domain\n\ntype OnlyInTests interface{ Now() }\n",
      "services/live/internal/domain/score.go":
        "package domain\n\n// type Commented interface{}\ntype Score struct{}\n",
      "services/live/internal/adapter/httpapi/router.go": "package httpapi\n\ntype Router interface{ Route() }\n",
      "services/live/internal/testsupport/clock.go":
        "package testsupport\n\ntype FakeClock struct{}\n\nfunc ClockContract() {}\n",
      "services/live/internal/testsupport/stores.go":
        "package testsupport\n\ntype FakeReplayStore struct{}\n\n// func ReplayStoreContract() {}\n\nfunc CacheContract() {}\n",
    });

    expect(exitCode).toBe(1);
    expect(output.match(/services\/live: port .*/g)).toEqual([
      "services/live: port Cache has no type FakeCache in internal/testsupport",
      "services/live: port ReplayStore has no func ReplayStoreContract in internal/testsupport",
    ]);
  });

  it.each([
    ["a struct field", "type Shot struct {\n\tOutcome interface{ String() string }\n}\n"],
    ["a struct field in a type group", "type (\n\tShot struct {\n\t\tOutcome interface{ String() string }\n\t}\n)\n"],
    ["a type constraint", "type Number interface{ ~int | ~float64 }\n"],
    ["a constraint of one type", "type ID interface{ string }\n"],
    ["an alias of any", "type Payload = any\n"],
    ["an alias of error", "type Failure = error\n"],
    ["a comparable constraint", "type Key interface{ comparable }\n"],
    [
      "a constraint that embeds another",
      "type Integer interface{ ~int | ~int64 }\n\ntype Number interface{ Integer }\n",
    ],
    ["a constraint of another package", 'import "cmp"\n\ntype Score interface{ cmp.Ordered }\n'],
    ["a struct over another package", 'import "time"\n\ntype Kickoff time.Time\n'],
    ["a variable in a var group", "var (\n\tDefault interface{ Now() } = nil\n)\n"],
    ["a block comment", "/*\ntype Clock interface{ Now() }\n*/\n"],
    ["a raw string", "const text = `\ntype Clock interface{ Now() }\n`\n"],
  ])("takes no Go port from %s of the domain", (_, code) => {
    const result = check({
      ...BASE,
      ".github/dependabot.yml": `${DEPENDABOT}${update("gomod", "/services/live")}`,
      "services/live/service.json": '{ "language": "go", "dependsOn": ["contracts/problem"] }',
      "services/live/go.mod":
        "module example.com/live\n\ngo 1.27.5\n\nrequire go.opentelemetry.io/contrib/instrumentation/net/http/otelhttp v0.73.0\n",
      "services/live/internal/domain/shot.go": `package domain\n\n${code}`,
    });

    expect(result).toMatchObject({ exitCode: 0 });
  });

  it.each([
    ["in a group opened with a comment", "type ( // See ADR-0012\n\tClock interface{ Now() }\n)\n"],
    ["with type parameters on several lines", "type Clock[\n\tT any,\n] interface {\n\tNow() T\n}\n"],
    ["in parentheses", "type Clock (interface{ Now() })\n"],
    ["after a comment on its line", "type (\n\t/* port */ Clock interface{ Now() }\n)\n"],
    ["as an alias", "type Clock = interface{ Now() }\n"],
    ["over an interface of another package", 'import "io"\n\ntype Clock = io.Reader\n'],
    ["over an interface that embeds another", 'import "io"\n\ntype Clock interface{ io.Reader }\n'],
    [
      "over an instance of a generic interface",
      "type Clock = source[int]\n\ntype source[T any] interface{ Now() T }\n",
    ],
    ["over an unexported interface", "type Clock clock\n\ntype clock interface{ Now() }\n"],
  ])("finds the Go port declared %s", (_, code) => {
    const { exitCode, output } = check({
      ...BASE,
      "services/live/service.json": '{ "language": "go", "dependsOn": ["contracts/problem"] }',
      "services/live/internal/domain/clock.go": `package domain\n\n${code}`,
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("services/live: port Clock has no type FakeClock in internal/testsupport");
    expect(output).toContain("services/live: port Clock has no func ClockContract in internal/testsupport");
  });

  it("finds the Go port next to a program that the go command leaves out of the build", () => {
    const { exitCode, output } = check({
      ...BASE,
      "services/live/service.json": '{ "language": "go", "dependsOn": ["contracts/problem"] }',
      "services/live/internal/domain/codegen.go": "//go:build ignore\n\npackage main\n\nfunc main() {}\n",
      "services/live/internal/domain/source.go": "package domain\n\ntype Source interface{ Next() string }\n",
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("services/live: port Source has no type FakeSource in internal/testsupport");
  });

  it("takes no Fake nor contract suite of a Go port from a method, a test file or testdata", () => {
    const { exitCode, output } = check({
      ...BASE,
      "services/live/service.json": '{ "language": "go", "dependsOn": ["contracts/problem"] }',
      "services/live/internal/domain/clock.go": "package domain\n\ntype Clock interface{ Now() }\n",
      "services/live/internal/domain/testdata/sample.go": "package sample\n\ntype Sample interface{ Do() }\n",
      "services/live/internal/testsupport/suite.go":
        "package testsupport\n\ntype suite struct{}\n\nfunc (suite) ClockContract() {}\n",
      "services/live/internal/testsupport/clock_test.go": "package testsupport\n\ntype FakeClock struct{}\n",
      "services/live/internal/testsupport/testdata/clock.go": "package testdata\n\ntype FakeClock struct{}\n",
    });

    expect(exitCode).toBe(1);
    expect(output.match(/services\/live: port .*/g)).toEqual([
      "services/live: port Clock has no type FakeClock in internal/testsupport",
      "services/live: port Clock has no func ClockContract in internal/testsupport",
    ]);
  });

  it("finds the Go port declared over an interface of another package of the domain", () => {
    const { exitCode, output } = check({
      ...BASE,
      "services/live/service.json": '{ "language": "go", "dependsOn": ["contracts/problem"] }',
      "services/live/go.mod": "module example.com/live\n\ngo 1.27.5\n",
      "services/live/internal/domain/replay/store.go":
        "package replay\n\ntype store interface{ Save() }\n\ntype Store = store\n",
      "services/live/internal/domain/store.go":
        'package domain\n\nimport "example.com/live/internal/domain/replay"\n\ntype ReplayStore = replay.Store\n',
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("services/live: port ReplayStore has no type FakeReplayStore in internal/testsupport");
  });

  it.each([
    ["does not parse", "type Clock interface{\n"],
    ["mixes two packages", "type Clock interface{ Now() }\n", { "a.go": "package other\n" }],
    ["declares a type that does not resolve", 'import "example.com/missing"\n\ntype Clock = missing.Clock\n'],
  ])("refuses a Go service whose domain %s", (_, code, others: Record<string, string> = {}) => {
    const { exitCode, output } = check({
      ...BASE,
      "services/live/service.json": '{ "language": "go", "dependsOn": ["contracts/problem"] }',
      "services/live/internal/domain/clock.go": `package domain\n\n${code}`,
      ...Object.fromEntries(
        Object.entries(others).map(([name, text]) => [`services/live/internal/domain/${name}`, text]),
      ),
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("services/live: its Go ports cannot be read");
  });

  it("refuses a font loaded from next/font/google", () => {
    const { exitCode, output } = check({
      ...BASE,
      "web/src/app/fonts.ts": 'import { Inter } from "next/font/google";\n',
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("web/src/app/fonts.ts: fonts are self-hosted");
  });

  it.each([
    ["bun", "/"],
    ["github-actions", "/"],
  ])("refuses a dependabot.yml without the %s entry for %s", (ecosystem, directory) => {
    const yml = `version: 2\nupdates:\n${[
      update("bun", "/"),
      update("github-actions", "/"),
      update("maven", "/services/catalog"),
    ]
      .filter((entry) => !entry.includes(`ecosystem: ${ecosystem}\n`))
      .join("")}`;
    const { exitCode, output } = check({ ...BASE, ".github/dependabot.yml": yml });

    expect(exitCode).toBe(1);
    expect(output).toContain(`dependabot.yml has no ${ecosystem} entry for ${directory}`);
  });

  it("refuses a Dockerfile that no docker entry of dependabot.yml lists", () => {
    const docker = `  - package-ecosystem: docker\n    directories: ["/services/catalog"]\n    schedule:\n      interval: weekly\n    open-pull-requests-limit: 5\n    groups:\n      all:\n        patterns: ["*"]\n`;
    const { exitCode, output } = check({
      ...BASE,
      ".github/dependabot.yml": `${DEPENDABOT}${docker}`,
      "services/catalog/Dockerfile": "FROM scratch\n",
      "web/service.json": '{ "language": "typescript", "dependsOn": ["contracts/problem"] }',
      "web/package.json": '{ "dependencies": { "@vercel/otel": "2.3.0" } }',
      "web/Dockerfile": 'FROM node:26-slim\nCMD ["node", "web/server.js"]\n',
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("dependabot.yml has no docker entry for /web");
    expect(output).not.toContain("docker entry for /services/catalog");
  });

  it("refuses a service that does not depend on contracts/problem", () => {
    const { exitCode, output } = check({
      ...BASE,
      "services/catalog/service.json": '{ "language": "java", "dependsOn": ["contracts/catalog"] }',
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("services/catalog/service.json: dependsOn must list contracts/problem");
  });

  it("refuses markdown at the root other than README, CLAUDE, LICENSE and SECURITY", () => {
    const { exitCode, output } = check({ ...BASE, "CLAUDE.md": "", "requisitos.md": "", "docs/compose.md": "" });

    expect(exitCode).toBe(1);
    expect(output).toContain("requisitos.md: the root keeps only README.md, CLAUDE.md, LICENSE.md, SECURITY.md");
    expect(output).not.toContain("CLAUDE.md:");
    expect(output).not.toContain("compose.md");
  });

  it("refuses prettier, tsx and tsc in a workspace or a workflow", () => {
    const { exitCode, output } = check({
      ...BASE,
      "package.json": '{ "workspaces": ["web"] }',
      "web/package.json": JSON.stringify({
        scripts: { typecheck: "tsc --noEmit", "format:check": "bun fmt --check ." },
        devDependencies: { prettier: "3.0.0", tsx: "4.0.0" },
      }),
      ".github/workflows/lint.yml": "jobs:\n  lint:\n    steps:\n      - run: npx prettier --check .\n",
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("web/package.json: depends on prettier");
    expect(output).toContain("web/package.json: depends on tsx");
    expect(output).toContain("web/package.json script typecheck: runs tsc");
    expect(output).not.toContain("script format:check");
    expect(output).toContain(".github/workflows/lint.yml: runs prettier");
  });

  it.each([
    [
      'FROM node:26-slim AS build\nFROM oven/bun:1.4.5-slim\nCMD ["bun", "web/server.js"]\n',
      "runs oven/bun:1.4.5-slim",
    ],
    ['FROM node:25-slim\nCMD ["node", "web/server.js"]\n', "runs node:25-slim"],
    ['FROM node:26-slim\nCMD ["bun", "web/server.js"]\n', "starts bun, not node"],
  ])("refuses a web image that does not run Next.js on Node LTS", (dockerfile, reason) => {
    const { exitCode, output } = check({ ...BASE, "web/Dockerfile": dockerfile });

    expect(exitCode).toBe(1);
    expect(output).toContain(`web/Dockerfile: the runtime stage ${reason}`);
  });

  it("accepts a web image whose runtime stage runs node on an even major", () => {
    const dockerfile = 'FROM oven/bun:1.4.5-slim AS bun\nFROM node:26-slim\nCMD ["node", "web/server.js"]\n';

    expect(check({ ...BASE, "web/Dockerfile": dockerfile })).toMatchObject({ exitCode: 0 });
  });

  it("refuses a service job whose language guard differs from the languages service.json accepts", () => {
    const { exitCode, output } = check({
      ...BASE,
      ".github/workflows/ci.yml": ciWorkflow(["typescript", "java", "python", "go", "rust"]),
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("ci.yml: the service job fails languages outside [typescript, java, python, go, rust]");
  });

  it("refuses a language without its static and test steps in the service job", () => {
    const { exitCode, output } = check({
      ...BASE,
      ".github/workflows/ci.yml": ciWorkflow(LANGUAGES, ["typescript", "java", "python"]),
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("ci.yml: the service job has no static step for go services");
    expect(output).toContain("ci.yml: the service job has no test step for go services");
  });

  it("refuses a service without the OpenTelemetry library of its language", () => {
    const { exitCode, output } = check({
      ...BASE,
      "services/stats/service.json": '{ "language": "python", "dependsOn": ["contracts/problem"] }',
      "services/stats/pyproject.toml": 'dependencies = ["fastapi"]\n',
      ".github/dependabot.yml": `${DEPENDABOT}${update("uv", "/services/stats")}`,
    });

    expect(exitCode).toBe(1);
    expect(output).toContain(
      "services/stats/pyproject.toml: instruments with opentelemetry-instrumentation-fastapi, the library of python",
    );
  });

  it.each([
    ["services/catalog/Dockerfile", 'ENTRYPOINT ["java", "-javaagent:/otel.jar", "-jar", "app.jar"]\n', "-javaagent"],
    [
      "compose.yaml",
      "services:\n  stats:\n    command: opentelemetry-instrument python -m stats\n",
      "opentelemetry-instrument",
    ],
  ])("refuses an instrumentation agent in %s", (path, text, agent) => {
    const { exitCode, output } = check({ ...BASE, [path]: text });

    expect(exitCode).toBe(1);
    expect(output).toContain(`${path}: starts the agent ${agent}`);
  });

  it.each([
    [".github/workflows/ci.yml", `${ciWorkflow()}      - run: go test -run Container ./...\n`, "go test -run"],
    [".github/workflows/ci.yml", `${ciWorkflow()}      - run: uv run pytest -k unit\n`, "pytest -k"],
    [".github/workflows/ci.yml", `${ciWorkflow()}      - run: ./mvnw test -Dtest=CatalogIT\n`, "-Dtest="],
    ["scripts/pre-push/main.ts", 'const go = ["go", "test", "-run", "Unit"];\n', '"-run"'],
  ])("refuses a test selection by name in %s (%s)", (path, text, filter) => {
    const { exitCode, output } = check({ ...BASE, [path]: text });

    expect(exitCode).toBe(1);
    expect(output).toContain(`${path}: selects tests by name (${filter}`);
  });

  it("refuses a test selection by name in a package.json script", () => {
    const { exitCode, output } = check({
      ...BASE,
      "package.json": JSON.stringify({ scripts: { "test:unit": "vitest run -t unit" } }),
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("package.json script test:unit: selects tests by name (vitest run -t");
  });

  const CATALOG_API = `paths:
  /teams/{id}:
    get:
      responses:
        "200":
          content:
            application/json:
              schema: { $ref: "#/components/schemas/Team" }
  /data-providers/{provider}/purge:
    post:
      tags: [management]
      responses:
        "200":
          content:
            application/json:
              schema: { $ref: "#/components/schemas/Purge" }
components:
  schemas:
    Team:
      type: object
      additionalProperties: false
      properties:
        id: { type: string }
        name: { $ref: "#/components/schemas/TeamName" }
    TeamName:
      type: object
      additionalProperties: false
      properties:
        name: { type: string }
    Purge:
      type: object
      properties:
        dataProvider: { type: string }
`;

  it("accepts a catalog API whose public schemas are closed and hold no External Reference", () => {
    expect(check({ ...BASE, "contracts/catalog/openapi.yaml": CATALOG_API })).toMatchObject({ exitCode: 0 });
  });

  it("refuses an External Reference or an open schema in a public operation of the catalog API", () => {
    const api = CATALOG_API.replace(
      "        name: { type: string }\n",
      "        name: { type: string }\n        externalId: { type: string }\n",
    ).replace(
      "    TeamName:\n      type: object\n      additionalProperties: false\n",
      "    TeamName:\n      type: object\n",
    );
    const { exitCode, output } = check({ ...BASE, "contracts/catalog/openapi.yaml": api });

    expect(exitCode).toBe(1);
    expect(output).toContain("TeamName.externalId puts an External Reference in a public operation");
    expect(output).toContain("TeamName answers a public operation, so it needs additionalProperties: false");
    expect(output).not.toContain("Purge");
  });

  it.each([
    [
      "contracts/catalog/openapi.yaml",
      CATALOG_API.replace("id: { type: string }", "crest: { type: string }"),
      "Team: keeps or shows a crest",
    ],
    [
      "services/catalog/src/main/resources/db/migration/V7__teams.sql",
      "ALTER TABLE teams ADD COLUMN crest_url text;\n",
      "V7__teams.sql: keeps or shows a crest",
    ],
    [
      "services/catalog/src/main/java/x/domain/Team.java",
      "record Team(String name, URI teamLogo) {}\n",
      "Team.java: keeps or shows a Logo",
    ],
    [
      "web/src/components/catalog/player.tsx",
      "export const Player = ({ photo }) => <img src={photo} />;\n",
      "player.tsx: keeps or shows a photo",
    ],
  ])("refuses a crest, a logo or a photo in the catalog (%s)", (path, text, reason) => {
    const { exitCode, output } = check({ ...BASE, [path]: text });

    expect(exitCode).toBe(1);
    expect(output).toContain(reason);
  });

  it("accepts words that only contain a logo, and comments about crests", () => {
    const { exitCode } = check({
      ...BASE,
      "web/src/components/catalog/list.tsx": "export const List = () => <p>Nenhuma Competição no catálogo.</p>;\n",
      "services/catalog/src/main/resources/db/migration/V1__teams.sql":
        "-- no crest is kept\nCREATE TABLE teams (id uuid);\n",
    });

    expect(exitCode).toBe(0);
  });

  it.each([
    ["ingestion", "127.0.0.1:8085:8000", "service ingestion publishes container port 8000, and it may publish none"],
    ["live", "8085:8080", "service live publishes container port 8080 on every address, not on 127.0.0.1"],
    ["live", "8080", "service live publishes container port 8080 on every address, not on 127.0.0.1"],
    ["live", "0.0.0.0:8085:8080", "service live publishes container port 8080 on 0.0.0.0, not on 127.0.0.1"],
    ["live", "192.168.0.10:8085:8080", "service live publishes container port 8080 on 192.168.0.10, not on 127.0.0.1"],
    ["live", "[::]:8085:8080", "service live publishes container port 8080 on ::, not on 127.0.0.1"],
    ["live", "127.0.0.1:8086:8081", "service live publishes container port 8081, and it may publish only 8080"],
    [
      "live",
      "127.0.0.1:8080-8081:8080-8081",
      "service live publishes container port 8081, and it may publish only 8080",
    ],
    ["live", "${BIND:-127.0.0.1}:8085:8080", "service live takes its ports or network from a variable"],
    ["web", "3000:3000", "service web publishes container port 3000 on every address, not on 127.0.0.1"],
    ["web", "0.0.0.0:3000:3000", "service web publishes container port 3000 on 0.0.0.0, not on 127.0.0.1"],
  ])("refuses the %s service publishing %s", (name, port, refusal) => {
    const compose = `services:\n  ${name}:\n    build: .\n    ports:\n      - "${port}"\n`;
    const { exitCode, output } = check({ ...BASE, "compose.yaml": compose });

    expect(exitCode).toBe(1);
    expect(output).toContain(`compose.yaml: ${refusal}`);
  });

  it.each(
    ["ingestion", "live", "web"].flatMap((name) =>
      ["host", "service:proxy", "container:proxy"].map((mode): [string, string] => [name, mode]),
    ),
  )("refuses the %s service with network_mode %s", (name, mode) => {
    const compose = `services:\n  ${name}:\n    build: .\n    network_mode: "${mode}"\n  proxy:\n    image: nginx\n    ports: ["8000:8000"]\n`;
    const { exitCode, output } = check({ ...BASE, "compose.yaml": compose });

    expect(exitCode).toBe(1);
    expect(output).toContain(`compose.yaml: service ${name} sets network_mode ${mode}`);
  });

  it.each([
    ["an external network", "external: true\n    name: host"],
    ["a macvlan network", "driver: macvlan"],
    ["a bridge with driver options", "driver_opts:\n      com.docker.network.bridge.gateway_mode_ipv4: routed"],
  ])("refuses the live service on %s", (_, network) => {
    const compose = `services:\n  live:\n    build: .\nnetworks:\n  default:\n    ${network}\n`;
    const { exitCode, output } = check({ ...BASE, "compose.yaml": compose });

    expect(exitCode).toBe(1);
    expect(output).toContain("compose.yaml: service live joins the network default, which is not a plain bridge");
  });

  it.each(["ingestion", "live"])("refuses a service that joins the network of the %s service", (name) => {
    const compose = `services:\n  ${name}:\n    build: .\n  proxy:\n    image: nginx\n    network_mode: "service:${name}"\n`;
    const { exitCode, output } = check({ ...BASE, "compose.yaml": compose });

    expect(exitCode).toBe(1);
    expect(output).toContain(`compose.yaml: service proxy shares the network of ${name}`);
  });

  it("refuses a service that joins the network of a container by its name", () => {
    const compose = `services:\n  live:\n    build: .\n  proxy:\n    image: nginx\n    network_mode: "container:ren-football-live-1"\n`;
    const { exitCode, output } = check({ ...BASE, "compose.yaml": compose });

    expect(exitCode).toBe(1);
    expect(output).toContain("compose.yaml: service proxy joins the network of a container");
  });

  it.each([
    ["extends", "services:\n  base:\n    image: nginx\n    KEY\n  live:\n    extends: base\n", {}],
    [
      "extends of another file",
      "services:\n  live:\n    extends:\n      file: other.yaml\n      service: api\n",
      { "other.yaml": "services:\n  api:\n    image: nginx\n    KEY\n" },
    ],
    [
      "include",
      "include: [other.yaml]\nservices: {}\n",
      { "other.yaml": "services:\n  live:\n    image: nginx\n    KEY\n" },
    ],
    [
      "an override file",
      "services:\n  live:\n    image: nginx\n",
      { "compose.override.yaml": "services:\n  live:\n    KEY\n" },
    ],
    ["a YAML anchor", "x-base: &base\n  KEY\nservices:\n  live:\n    <<: *base\n    image: nginx\n", {}],
  ])("refuses what the live service gets through %s", (_, compose, others: Record<string, string>) => {
    const withKey = (key: string) =>
      Object.fromEntries(
        Object.entries({ "compose.yaml": compose, ...others }).map(([path, text]) => [path, text.replace("KEY", key)]),
      );

    expect(check({ ...BASE, ...withKey('ports: ["8085:8080"]') }).output).toContain(
      "service live publishes container port 8080 on every address",
    );
    expect(check({ ...BASE, ...withKey("network_mode: host") }).output).toContain(
      "service live sets network_mode host",
    );
  });

  it("refuses the image of the live service published under another service name", () => {
    const compose = `services:\n  replay:\n    build:\n      context: .\n      dockerfile: services/live/Dockerfile\n    ports: ["8085:8080"]\n`;
    const { exitCode, output } = check({ ...BASE, "compose.yaml": compose });

    expect(exitCode).toBe(1);
    expect(output).toContain("compose.yaml: service replay publishes container port 8080 on every address");
  });

  it("refuses a Compose file that docker compose does not resolve", () => {
    const { exitCode, output } = check({ ...BASE, "compose.yaml": "services:\n  live:\n    extends: missing\n" });

    expect(exitCode).toBe(1);
    expect(output).toContain("compose.yaml: docker compose does not resolve it");
  });

  it("accepts the local-only services on 127.0.0.1 and any port of the other services", () => {
    const compose = `services:
  ingestion:
    build: .
    expose: ["8000"]
  live:
    build: .
    profiles: [live]
    ports: ["127.0.0.1:8085:8080"]
  web:
    build: .
    ports: ["127.0.0.1:3000:3000"]
  other:
    image: nginx
    ports: ["80:80"]
`;

    expect(check({ ...BASE, "compose.yaml": compose })).toMatchObject({ exitCode: 0 });
  });
});
