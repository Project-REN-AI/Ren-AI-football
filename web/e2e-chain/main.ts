// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { type ChildProcess, spawn } from "node:child_process";
import { fileURLToPath } from "node:url";
import { COMPOSE, REPOSITORY } from "./stack";

const WEB = fileURLToPath(new URL("..", import.meta.url));
const HEALTHY_WITHIN_SECONDS = "240";

let running: ChildProcess | undefined;
let interrupted = false;
for (const signal of ["SIGINT", "SIGTERM"] as const) {
  process.on(signal, () => {
    interrupted = true;
    running?.kill(signal);
  });
}

async function run(program: string, args: readonly string[], cwd: string): Promise<string | null> {
  console.log(`$ ${program} ${args.join(" ")}`);
  const child = spawn(program, args, { cwd, stdio: ["ignore", "pipe", "pipe"] });
  running = child;
  let output = "";
  for (const [from, to] of [
    [child.stdout, process.stdout],
    [child.stderr, process.stderr],
  ] as const) {
    from.on("data", (chunk: Buffer) => {
      output += chunk.toString();
      to.write(chunk);
    });
  }
  const outcome = await new Promise<string>((resolve) => {
    child.on("error", ({ message }) => resolve(message));
    child.on("close", (status, signal) => resolve(`${program} exited ${status ?? signal}`));
  });
  return outcome === `${program} exited 0` ? null : `${outcome}\n${output}`;
}

function compose(...args: readonly string[]): Promise<string | null> {
  return run("docker", [...COMPOSE, ...args], REPOSITORY);
}

function takeDown(): Promise<string | null> {
  return compose("down", "--volumes", "--remove-orphans");
}

async function firstFailure(steps: readonly (() => Promise<string | null>)[]): Promise<string | null> {
  for (const step of steps) {
    const failure = await step();
    if (failure !== null || interrupted) return failure ?? "interrupted";
  }
  return null;
}

const failure = await firstFailure([
  takeDown,
  () => compose("--progress", "plain", "build"),
  () => compose("up", "--detach", "--wait", "--wait-timeout", HEALTHY_WITHIN_SECONDS),
  () => run("playwright", ["test", "--config", "playwright.chain.config.ts"], WEB),
]);
if (failure !== null) {
  await compose("logs", "--no-color", "--timestamps");
  await compose("ps", "--all");
}
const leftover = await takeDown();
if (failure !== null || leftover !== null) {
  console.error(`the chain failed: ${failure ?? leftover}`);
  process.exitCode = 1;
}
