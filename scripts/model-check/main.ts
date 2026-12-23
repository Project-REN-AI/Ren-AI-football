// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { existsSync, mkdtempSync, readdirSync, readFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join, resolve } from "node:path";
import { parseArgs } from "node:util";

const USAGE =
  "usage: model-check --tlc <tla2tools.jar> <spec-directory>; exits 1 when a model does not end as models.json expects, 2 when TLC cannot run";
const MANIFEST = "models.json";
const JAVA_FAILED_TO_START = 1;
const NAME = /^\w+$/;

interface Expectation {
  readonly description: string;
  readonly exitCode: number;
  readonly line: string;
}

interface Model {
  readonly module: string;
  readonly config: string;
  readonly expected: Expectation;
}

interface Run {
  readonly exitCode: number;
  readonly output: string;
}

class CannotRunError extends Error {}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isName(value: unknown): value is string {
  return typeof value === "string" && NAME.test(value);
}

function parseExpectation(value: unknown, at: string): Expectation {
  if (value === "no-error") {
    return { description: "no error", exitCode: 0, line: "Model checking completed. No error has been found." };
  }
  if (value === "violated-property") {
    return {
      description: "a violated temporal property",
      exitCode: 13,
      line: "Error: Temporal properties were violated.",
    };
  }
  const invariant = isRecord(value) ? value["violatedInvariant"] : undefined;
  if (!isName(invariant)) {
    throw new Error(`${at}.expect must be "no-error", "violated-property" or {"violatedInvariant": "<name>"}`);
  }
  return {
    description: `invariant ${invariant} violated`,
    exitCode: 12,
    line: `Error: Invariant ${invariant} is violated.`,
  };
}

function parseModel(value: unknown, index: number): Model {
  const at = `${MANIFEST}[${index}]`;
  if (!isRecord(value) || !isName(value["module"]) || !isName(value["config"])) {
    throw new Error(`${at} must name a module and a config, without extension`);
  }
  return {
    module: value["module"],
    config: value["config"],
    expected: parseExpectation(value["expect"], at),
  };
}

function readModels(directory: string): Model[] {
  const manifest: unknown = JSON.parse(readFileSync(join(directory, MANIFEST), "utf8"));
  if (!Array.isArray(manifest)) throw new Error(`${MANIFEST} must be an array of models`);
  const models = manifest.map(parseModel);
  if (!models.some(({ expected }) => expected.exitCode === 0)) {
    throw new Error(`${MANIFEST} has no model that must pass`);
  }
  const listed = new Set(models.map(({ config }) => `${config}.cfg`));
  const unlisted = readdirSync(directory).filter((file) => file.endsWith(".cfg") && !listed.has(file));
  if (unlisted.length > 0) throw new Error(`${MANIFEST} does not list ${unlisted.toSorted().join(", ")}`);
  return models;
}

function runTlc(tlc: string, directory: string, { module, config }: Model): Run {
  const states = mkdtempSync(join(tmpdir(), "model-check-"));
  try {
    const result = spawnSync(
      "java",
      [
        "-XX:+UseParallelGC",
        "-jar",
        tlc,
        "-workers",
        "auto",
        "-metadir",
        states,
        "-config",
        `${config}.cfg`,
        `${module}.tla`,
      ],
      { cwd: directory, encoding: "utf8", maxBuffer: 64 * 1024 * 1024 },
    );
    if (result.error !== undefined) throw new CannotRunError(`cannot run java: ${result.error.message}`);
    const output = result.stdout + result.stderr;
    if (result.status === null) {
      console.log(output);
      throw new CannotRunError(`TLC was killed by ${result.signal} on ${config}`);
    }
    if (result.status === JAVA_FAILED_TO_START) {
      console.log(output);
      throw new CannotRunError(`java did not start TLC on ${config}`);
    }
    return { exitCode: result.status, output };
  } finally {
    rmSync(states, { recursive: true, force: true });
  }
}

function endsAsExpected({ exitCode, line }: Expectation, run: Run): boolean {
  return run.exitCode === exitCode && run.output.split(/\r?\n/).includes(line);
}

function check(tlc: string, directory: string, model: Model): string | undefined {
  console.log(`== ${model.config} (${model.module}): expecting ${model.expected.description}`);
  const run = runTlc(tlc, directory, model);
  console.log(run.output);
  if (endsAsExpected(model.expected, run)) return undefined;
  return `${model.config}: expected ${model.expected.description}, TLC exited ${run.exitCode} without it`;
}

function main(argv: readonly string[]): number {
  const { values, positionals } = parseArgs({
    args: [...argv],
    options: { tlc: { type: "string" } },
    allowPositionals: true,
  });
  const [directory, ...rest] = positionals;
  if (values.tlc === undefined || directory === undefined || rest.length > 0) throw new Error(USAGE);
  const tlc = resolve(values.tlc);
  if (!existsSync(tlc)) throw new CannotRunError(`no TLC at ${tlc}`);

  const models = readModels(directory);
  const failures = models.flatMap((model) => check(tlc, directory, model) ?? []);
  if (failures.length > 0) {
    console.log("model check: violated");
    for (const failure of failures) console.log(`  ${failure}`);
    return 1;
  }
  console.log("model check: ok");
  for (const { config, expected } of models) console.log(`  ${config}: ${expected.description}`);
  return 0;
}

try {
  process.exitCode = main(process.argv.slice(2));
} catch (error) {
  console.error(`model check: ${error instanceof Error ? error.message : String(error)}`);
  process.exitCode = error instanceof CannotRunError ? 2 : 1;
}
