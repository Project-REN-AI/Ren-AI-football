// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawn } from "node:child_process";
import { constants } from "node:os";
import { parseArgs } from "node:util";

const USAGE =
  "usage: rate-limit-retry [--attempts N] [--delay SECONDS] -- <command> [args...]; exits 75 (EX_TEMPFAIL) when the last attempt still failed with HTTP 429 from a Maven registry";

const MAVEN_REGISTRY_429 = [
  /Could not transfer artifact \S+ from\/to .*(?:HTTP Status|status code): 429\b/,
  /Maven registry \S+ query status: 429\b/,
];

const EX_TEMPFAIL = 75;

interface Options {
  readonly attempts: number;
  readonly delaySeconds: number;
  readonly command: readonly [string, ...string[]];
}

function nonNegativeInteger(value: string, option: string): number {
  if (!/^\d+$/.test(value)) throw new Error(`${option} must be a non-negative integer, got ${JSON.stringify(value)}`);
  return Number(value);
}

function parseOptions(argv: readonly string[]): Options {
  const { values, positionals } = parseArgs({
    args: [...argv],
    options: {
      attempts: { type: "string", default: "3" },
      delay: { type: "string", default: "30" },
    },
    allowPositionals: true,
  });
  const attempts = nonNegativeInteger(values.attempts, "--attempts");
  if (attempts < 1) throw new Error("--attempts must be at least 1");
  const [program, ...args] = positionals;
  if (program === undefined || !argv.includes("--")) throw new Error("missing command after --");
  return { attempts, delaySeconds: nonNegativeInteger(values.delay, "--delay"), command: [program, ...args] };
}

function escapeAnnotation(message: string): string {
  return message.replaceAll("%", "%25").replaceAll("\r", "%0D").replaceAll("\n", "%0A");
}

function exitStatus(code: number | null, signal: NodeJS.Signals | null): number {
  if (code !== null) return code;
  return 128 + (signal === null ? 0 : constants.signals[signal]);
}

function run([program, ...args]: readonly [string, ...string[]]): Promise<{ status: number; rateLimited: boolean }> {
  return new Promise((resolve, reject) => {
    const child = spawn(program, args, { stdio: ["inherit", "pipe", "pipe"] });
    let rateLimited = false;
    const partialLines = { stdout: "", stderr: "" };
    const scan = (stream: keyof typeof partialLines, text: string): void => {
      const lines = (partialLines[stream] + text).split("\n");
      partialLines[stream] = lines.pop() ?? "";
      if (!rateLimited) rateLimited = lines.some((line) => MAVEN_REGISTRY_429.some((pattern) => pattern.test(line)));
    };
    child.stdout.on("data", (chunk: Buffer) => {
      process.stdout.write(chunk);
      scan("stdout", chunk.toString());
    });
    child.stderr.on("data", (chunk: Buffer) => {
      process.stderr.write(chunk);
      scan("stderr", chunk.toString());
    });
    child.on("error", reject);
    child.on("close", (code, signal) => {
      scan("stdout", "\n");
      scan("stderr", "\n");
      resolve({ status: exitStatus(code, signal), rateLimited });
    });
  });
}

async function main(argv: readonly string[]): Promise<number> {
  let options: Options;
  try {
    options = parseOptions(argv);
  } catch (error) {
    console.error(`rate-limit-retry: ${error instanceof Error ? error.message : String(error)}`);
    console.error(USAGE);
    return 1;
  }
  const name = escapeAnnotation(options.command.join(" "));
  for (let attempt = 1; ; attempt += 1) {
    const { status, rateLimited } = await run(options.command);
    if (status === 0 || !rateLimited) return status;
    if (attempt === options.attempts) {
      process.stdout.write(
        `\n::error title=HTTP 429 rate limit::${name} exited ${status} after ${attempt} attempts rate limited with HTTP 429 by a Maven registry; this is an infrastructure failure, not a defect in the change: run it again later\n`,
      );
      return EX_TEMPFAIL;
    }
    const wait = options.delaySeconds * attempt;
    process.stdout.write(
      `\nrate-limit-retry: HTTP 429 on attempt ${attempt} of ${options.attempts}, retrying in ${wait} s\n`,
    );
    await new Promise((resolve) => setTimeout(resolve, wait * 1000));
  }
}

process.exitCode = await main(process.argv.slice(2));
