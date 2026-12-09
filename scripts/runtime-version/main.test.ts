// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));
const DIGEST = "@sha256:0000000000000000000000000000000000000000000000000000000000000000";

function runRuntimeVersion(files: Readonly<Record<string, string>>): { exitCode: number | null; output: string } {
  const repository = mkdtempSync(join(tmpdir(), "runtime-version-"));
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

const MAJOR = '["version-update:semver-major"]';
const MAJOR_AND_MINOR = '["version-update:semver-major", "version-update:semver-minor"]';

function dependabot(directories: readonly string[], ignores: Readonly<Record<string, string>>): string {
  const ignoreLines = Object.entries(ignores).flatMap(([image, updateTypes]) => [
    `      - dependency-name: ${image}`,
    `        update-types: ${updateTypes}`,
  ]);
  return [
    "version: 2",
    "updates:",
    "  - package-ecosystem: docker",
    "    directories:",
    ...directories.map((directory) => `      - ${directory}`),
    "    schedule:",
    "      interval: weekly",
    ...(ignoreLines.length > 0 ? ["    ignore:", ...ignoreLines] : []),
    "",
  ].join("\n");
}

const PYTHON_SERVICE = {
  "services/python-example/service.json": '{ "language": "python" }',
  "services/python-example/.python-version": "3.13\n",
  "services/python-example/Dockerfile": [
    `FROM python:3.13.18-slim-trixie${DIGEST} AS build`,
    "RUN true",
    `FROM python:3.13.18-slim-trixie${DIGEST}`,
    "",
  ].join("\n"),
};

const JAVA_SERVICE = {
  "services/java-example/service.json": '{ "language": "java" }',
  "services/java-example/pom.xml": "<project><properties><java.version>25</java.version></properties></project>\n",
  "services/java-example/Dockerfile": [
    "FROM scratch AS maven-home",
    `FROM eclipse-temurin:25.0.5.1_2-jdk-alpine-3.24${DIGEST} AS build`,
    `FROM eclipse-temurin:25.0.5.1_2-jre-alpine-3.24${DIGEST}`,
    "",
  ].join("\n"),
};

const GO_SERVICE = {
  "services/go-example/service.json": '{ "language": "go" }',
  "services/go-example/go.mod": "module example.com/go-example\n\ngo 1.27.4\n",
  "services/go-example/Dockerfile": [
    `FROM golang:1.27.4-alpine3.24${DIGEST} AS build`,
    `FROM alpine:3.24.4${DIGEST}`,
    "",
  ].join("\n"),
};

const WEB = {
  "web/service.json": '{ "language": "typescript" }',
  "web/package.json": '{ "name": "@ren-football/web", "engines": { "node": "26" } }\n',
  "web/Dockerfile": [
    `FROM oven/bun:1.4.5-slim${DIGEST} AS bun`,
    `FROM node:26-bookworm-slim${DIGEST} AS build`,
    `FROM node:26-bookworm-slim${DIGEST}`,
    "",
  ].join("\n"),
};

const ALL_SERVICES = { ...PYTHON_SERVICE, ...JAVA_SERVICE, ...GO_SERVICE, ...WEB };
const ALL_DIRECTORIES = ["/web", "/services/go-example", "/services/python-example", "/services/java-example"];
const ALL_IGNORES = {
  python: MAJOR_AND_MINOR,
  "eclipse-temurin": MAJOR,
  golang: MAJOR_AND_MINOR,
  node: MAJOR,
};

describe("runtime version CLI", { timeout: 30_000 }, () => {
  it("passes when every runtime image matches the version its service declares and Dependabot keeps it on that line", () => {
    const { exitCode, output } = runRuntimeVersion({
      ...ALL_SERVICES,
      ".github/dependabot.yml": dependabot(ALL_DIRECTORIES, ALL_IGNORES),
    });

    expect(output).toContain("runtime version: ok");
    expect(output).toContain("services/python-example: python 3.13");
    expect(output).toContain("services/java-example: java 25");
    expect(output).toContain("services/go-example: go 1.27");
    expect(output).toContain("web: node 26");
    expect(exitCode).toBe(0);
  });

  it("fails a python image on another minor than .python-version", () => {
    const { exitCode, output } = runRuntimeVersion({
      ...PYTHON_SERVICE,
      "services/python-example/Dockerfile": `FROM python:3.15.2-slim-trixie${DIGEST}\n`,
      ".github/dependabot.yml": dependabot(["/services/python-example"], { python: MAJOR_AND_MINOR }),
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("runtime version: fail");
    expect(output).toContain(
      "services/python-example/Dockerfile:1: python:3.15.2-slim-trixie is python 3.15, services/python-example/.python-version declares 3.13",
    );
  });

  it("fails a python tag that only shares the prefix of the declared minor", () => {
    const { exitCode, output } = runRuntimeVersion({
      ...PYTHON_SERVICE,
      "services/python-example/Dockerfile": `FROM python:3.130-slim${DIGEST}\n`,
      ".github/dependabot.yml": dependabot(["/services/python-example"], { python: MAJOR_AND_MINOR }),
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("python:3.130-slim is python 3.130");
  });

  it("fails a temurin image on another major than java.version", () => {
    const { exitCode, output } = runRuntimeVersion({
      ...JAVA_SERVICE,
      "services/java-example/Dockerfile": [
        `FROM eclipse-temurin:27-jdk-alpine-3.24${DIGEST} AS build`,
        `FROM eclipse-temurin:25.0.5.1_2-jre-alpine-3.24${DIGEST}`,
        "",
      ].join("\n"),
      ".github/dependabot.yml": dependabot(["/services/java-example"], { "eclipse-temurin": MAJOR }),
    });

    expect(exitCode).toBe(1);
    expect(output).toContain(
      "services/java-example/Dockerfile:1: eclipse-temurin:27-jdk-alpine-3.24 is java 27, services/java-example/pom.xml declares 25",
    );
    expect(output).not.toContain("Dockerfile:2");
  });

  it("fails a golang image on another minor than go.mod", () => {
    const { exitCode, output } = runRuntimeVersion({
      ...GO_SERVICE,
      "services/go-example/Dockerfile": `FROM golang:1.28.0-alpine3.24${DIGEST} AS build\n`,
      ".github/dependabot.yml": dependabot(["/services/go-example"], { golang: MAJOR_AND_MINOR }),
    });

    expect(exitCode).toBe(1);
    expect(output).toContain(
      "services/go-example/Dockerfile:1: golang:1.28.0-alpine3.24 is go 1.28, services/go-example/go.mod declares 1.27",
    );
  });

  it("fails a node image on another major than engines.node", () => {
    const { exitCode, output } = runRuntimeVersion({
      ...WEB,
      "web/Dockerfile": `FROM --platform=linux/amd64 node:27-bookworm-slim${DIGEST}\n`,
      ".github/dependabot.yml": dependabot(["/web"], { node: MAJOR }),
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("web/Dockerfile:1: node:27-bookworm-slim is node 27, web/package.json declares 26");
  });

  it("fails a Dockerfile with no runtime image for its service's language", () => {
    const { exitCode, output } = runRuntimeVersion({
      ...GO_SERVICE,
      "services/go-example/Dockerfile": `FROM alpine:3.24.4${DIGEST}\n`,
      ".github/dependabot.yml": dependabot(["/services/go-example"], { golang: MAJOR_AND_MINOR }),
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("services/go-example/Dockerfile: no golang image");
  });

  it("fails a service whose runtime version is not declared", () => {
    const { exitCode, output } = runRuntimeVersion({
      "web/service.json": '{ "language": "typescript" }',
      "web/package.json": '{ "name": "@ren-football/web" }\n',
      "web/Dockerfile": `FROM node:26-bookworm-slim${DIGEST}\n`,
      ".github/dependabot.yml": dependabot(["/web"], { node: MAJOR }),
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("web/package.json: no engines.node");
  });

  it("fails when Dependabot may move a runtime image off its line", () => {
    const { exitCode, output } = runRuntimeVersion({
      ...PYTHON_SERVICE,
      ...JAVA_SERVICE,
      ".github/dependabot.yml": dependabot(["/services/python-example", "/services/java-example"], {
        python: MAJOR,
      }),
    });

    expect(exitCode).toBe(1);
    expect(output).toContain(
      ".github/dependabot.yml: docker update for /services/python-example does not ignore version-update:semver-minor of python",
    );
    expect(output).toContain(
      ".github/dependabot.yml: docker update for /services/java-example does not ignore version-update:semver-major of eclipse-temurin",
    );
  });

  it("fails a Dockerfile that no Dependabot docker update covers", () => {
    const { exitCode, output } = runRuntimeVersion({
      ...GO_SERVICE,
      ".github/dependabot.yml": dependabot(["/web"], { golang: MAJOR_AND_MINOR }),
    });

    expect(exitCode).toBe(1);
    expect(output).toContain(".github/dependabot.yml: no docker update for /services/go-example");
  });

  it("accepts a Dependabot docker update with a single directory", () => {
    const { exitCode, output } = runRuntimeVersion({
      ...GO_SERVICE,
      ".github/dependabot.yml": [
        "version: 2",
        "updates:",
        "  - package-ecosystem: docker",
        "    directory: /services/go-example",
        "    ignore:",
        "      - dependency-name: golang",
        `        update-types: ${MAJOR_AND_MINOR}`,
        "",
      ].join("\n"),
    });

    expect(output).toContain("runtime version: ok");
    expect(exitCode).toBe(0);
  });

  it("fails a TypeScript service without package.json instead of crashing", () => {
    const { exitCode, output } = runRuntimeVersion({
      "web/service.json": '{ "language": "typescript" }',
      "web/Dockerfile": `FROM node:26-bookworm-slim${DIGEST}\n`,
      ".github/dependabot.yml": dependabot(["/web"], { node: MAJOR }),
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("web/package.json: no engines.node");
  });

  it("fails with a message, not a stack trace, on a malformed service.json", () => {
    const { exitCode, output } = runRuntimeVersion({
      "web/service.json": "{ not json",
      "web/Dockerfile": `FROM node:26-bookworm-slim${DIGEST}\n`,
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("runtime version: fail");
    expect(output).not.toContain("    at ");
  });

  it("skips a service without a Dockerfile", () => {
    const { exitCode, output } = runRuntimeVersion({
      "services/contract-only/service.json": '{ "language": "python" }',
      ".github/dependabot.yml": dependabot([], {}),
    });

    expect(output).toContain("runtime version: ok");
    expect(exitCode).toBe(0);
  });
});
