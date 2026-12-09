// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { mkdtempSync, readFileSync, rmSync, symlinkSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { afterEach, describe, expect, it } from "vitest";

const web = fileURLToPath(new URL("..", import.meta.url));
const C3_COMMAND = "vitest run --project 'unit*' --sequence.shuffle --sequence.seed=$REN_FOOTBALL_TEST_SEED";
const fixtures: string[] = [];
let runs = 0;

afterEach(() => {
  for (const fixture of fixtures.splice(0)) rmSync(fixture, { recursive: true, force: true });
});

function suiteFixture(): string {
  const root = mkdtempSync(join(tmpdir(), "test-seed-reproduction-"));
  fixtures.push(root);
  symlinkSync(join(web, "node_modules"), join(root, "node_modules"));
  const helper = join(web, "src", "testing", "test-seed.ts");
  writeFileSync(
    join(root, "order.test.ts"),
    [
      'import { appendFileSync } from "node:fs";',
      'import { it } from "vitest";',
      `import { testSeed } from ${JSON.stringify(helper)};`,
      'for (const name of ["a", "b", "c", "d", "e", "f", "g", "h"]) {',
      '  it(name, () => appendFileSync(process.env.ORDER_LOG ?? "", `${testSeed()} ${name}\\n`));',
      "}",
      "",
    ].join("\n"),
  );
  return root;
}

interface Run {
  readonly log: string[];
  readonly stderr: string;
}

function runSuite(root: string, command: string, seed?: string): Run {
  const log = join(root, `order-${(runs += 1)}.log`);
  const env: NodeJS.ProcessEnv = {
    ...process.env,
    PATH: `${join(web, "node_modules", ".bin")}:${process.env.PATH ?? ""}`,
    ORDER_LOG: log,
    REN_FOOTBALL_TEST_SEED: seed,
  };
  for (const name of Object.keys(env)) if (name.startsWith("VITEST") || env[name] === undefined) delete env[name];
  const run = spawnSync("sh", ["-c", `${command} --config ${join(web, "vitest.config.ts")} --root ${root}`], {
    cwd: root,
    encoding: "utf8",
    env,
  });
  expect(run).toMatchObject({ status: 0 });
  return { log: readFileSync(log, "utf8").trim().split("\n"), stderr: run.stderr };
}

describe("REN_FOOTBALL_TEST_SEED in the web test run", () => {
  it("makes the C3 command repeat the same test order and the same seed", () => {
    const root = suiteFixture();

    const first = runSuite(root, C3_COMMAND, "7");
    const second = runSuite(root, C3_COMMAND, "7");

    expect(second.log).toEqual(first.log);
    expect(first.log).toHaveLength(8);
    expect(first.log.every((line) => line.startsWith("7 "))).toBe(true);
  });

  it("prints a drawn seed that reproduces the run through the C3 command", () => {
    const root = suiteFixture();

    const drawn = runSuite(root, "vitest run --project 'unit*' --sequence.shuffle");
    const seed = /REN_FOOTBALL_TEST_SEED=(\d+)/.exec(drawn.stderr)?.[1];

    expect(seed).toBeDefined();
    expect(drawn.log.every((line) => line.startsWith(`${seed} `))).toBe(true);
    expect(runSuite(root, C3_COMMAND, seed).log).toEqual(drawn.log);
  });
});
