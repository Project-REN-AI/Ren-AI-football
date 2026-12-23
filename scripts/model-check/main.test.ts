// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { chmodSync, mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));
const BUN = spawnSync("bun", ["-e", "console.log(process.execPath)"], { encoding: "utf8" }).stdout.trim();
const NO_ERROR = "Model checking completed. No error has been found.";
const FAKE_JAVA = `#!/bin/sh
while [ "$1" != -config ]; do shift; done
name=\${2%.cfg}
cat "$name.output"
[ -f "$name.kill" ] && kill -KILL $$
exit "$(cat "$name.exit")"
`;

interface TlcRun {
  readonly exit: number;
  readonly output: string;
}

interface Fixture {
  readonly manifest: unknown;
  readonly runs?: Readonly<Record<string, TlcRun>>;
  readonly files?: Readonly<Record<string, string>>;
  readonly tlc?: boolean;
  readonly java?: boolean;
}

function modelCheck({ manifest, runs = {}, files = {}, tlc = true, java = true }: Fixture) {
  const root = mkdtempSync(join(tmpdir(), "model-check-test-"));
  const write = (path: string, content: string): void => {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), content);
  };
  try {
    mkdirSync(join(root, "bin"));
    write("spec/models.json", JSON.stringify(manifest));
    if (tlc) write("tla2tools.jar", "");
    if (java) {
      write("bin/java", FAKE_JAVA);
      chmodSync(join(root, "bin/java"), 0o755);
    }
    for (const [name, { exit, output }] of Object.entries(runs)) {
      write(`spec/${name}.cfg`, "");
      write(`spec/${name}.output`, `${output}\n`);
      write(`spec/${name}.exit`, String(exit));
    }
    for (const [path, content] of Object.entries(files)) write(`spec/${path}`, content);
    const path = java ? `${join(root, "bin")}:${process.env["PATH"] ?? ""}` : join(root, "bin");
    const args = [CLI, "--tlc", join(root, "tla2tools.jar"), join(root, "spec")];
    const result = spawnSync(BUN, args, {
      encoding: "utf8",
      env: { ...process.env, PATH: path },
    });
    return { exitCode: result.status, output: result.stdout + result.stderr };
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
}

const SOUND = { module: "Consumer", config: "Consumer", expect: "no-error" };
const PASSED: TlcRun = { exit: 0, output: NO_ERROR };
const INVARIANT_VARIANT = {
  module: "Broken",
  config: "Broken",
  expect: { violatedInvariant: "NothingLost" },
};
const PROPERTY_VARIANT = { module: "Broken", config: "Broken", expect: "violated-property" };

describe("model check CLI", () => {
  it("passes when the sound model has no error and each variant is rejected for its declared reason", () => {
    const { exitCode, output } = modelCheck({
      manifest: [SOUND, INVARIANT_VARIANT, { ...PROPERTY_VARIANT, config: "Stuck" }],
      runs: {
        Consumer: PASSED,
        Broken: { exit: 12, output: "Error: Invariant NothingLost is violated." },
        Stuck: { exit: 13, output: "Error: Temporal properties were violated." },
      },
    });

    expect(exitCode).toBe(0);
    expect(output).toContain(NO_ERROR);
    expect(output).toContain("model check: ok");
    expect(output).toContain("Broken: invariant NothingLost violated");
    expect(output).toContain("Stuck: a violated temporal property");
  });

  it.each<{ name: string; run: TlcRun }>([
    { name: "breaks an invariant", run: { exit: 12, output: "Error: Invariant NothingLost is violated." } },
    { name: "deadlocks", run: { exit: 11, output: "Error: Deadlock reached." } },
    { name: "does not parse", run: { exit: 150, output: "*** Parse Error ***" } },
    { name: "exits 0 without finishing", run: { exit: 0, output: "Usage: java tlc2.TLC [-option] inputfile" } },
  ])("fails when the sound model $name", ({ run }) => {
    const { exitCode, output } = modelCheck({ manifest: [SOUND], runs: { Consumer: run } });

    expect(exitCode).toBe(1);
    expect(output).toContain(run.output);
    expect(output).toContain(`Consumer: expected no error, TLC exited ${run.exit} without it`);
  });

  it.each<{ name: string; variant: unknown; run: TlcRun }>([
    { name: "passes", variant: INVARIANT_VARIANT, run: PASSED },
    {
      name: "breaks another invariant",
      variant: INVARIANT_VARIANT,
      run: { exit: 12, output: "Error: Invariant TypeOK is violated." },
    },
    {
      name: "does not parse but names the invariant",
      variant: INVARIANT_VARIANT,
      run: { exit: 150, output: "Error: Invariant NothingLost is violated." },
    },
    {
      name: "breaks an invariant instead of the property",
      variant: PROPERTY_VARIANT,
      run: { exit: 12, output: "Error: Invariant NothingLost is violated." },
    },
    { name: "passes instead of breaking the property", variant: PROPERTY_VARIANT, run: PASSED },
  ])("fails when the variant $name", ({ variant, run }) => {
    const { exitCode, output } = modelCheck({
      manifest: [SOUND, variant],
      runs: { Consumer: PASSED, Broken: run },
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("model check: violated");
    expect(output).toMatch(/Broken: expected .* violated|Broken: expected a violated/);
  });

  it.each([
    { name: "is not an array", manifest: {}, reason: "models.json must be an array" },
    { name: "is empty", manifest: [], reason: "no model that must pass" },
    { name: "has only variants", manifest: [INVARIANT_VARIANT], reason: "no model that must pass" },
    { name: "names no module", manifest: [{ ...SOUND, module: "" }], reason: "must name a module" },
    { name: "has an unknown expectation", manifest: [{ ...SOUND, expect: "ok" }], reason: "expect must be" },
  ])("fails when the manifest $name", ({ manifest, reason }) => {
    const { exitCode, output } = modelCheck({ manifest });

    expect(exitCode).toBe(1);
    expect(output).toContain(reason);
  });

  it("fails when a config of the directory is not in the manifest", () => {
    const { exitCode, output } = modelCheck({
      manifest: [SOUND],
      runs: { Consumer: PASSED },
      files: { "Forgotten.cfg": "" },
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("models.json does not list Forgotten.cfg");
  });

  it.each([
    { name: "TLC is absent", fixture: { tlc: false }, reason: "no TLC at" },
    { name: "Java is absent", fixture: { java: false }, reason: "cannot run java" },
    {
      name: "Java cannot open the jar",
      fixture: { runs: { Consumer: { exit: 1, output: "Error: Invalid or corrupt jarfile tla2tools.jar" } } },
      reason: "java did not start TLC on Consumer",
    },
    { name: "TLC is killed", fixture: { files: { "Consumer.kill": "" } }, reason: "TLC was killed by SIGKILL" },
  ])("exits 2, not 1, when $name", ({ fixture, reason }) => {
    const { exitCode, output } = modelCheck({ manifest: [SOUND], runs: { Consumer: PASSED }, ...fixture });

    expect(exitCode).toBe(2);
    expect(output).toContain(reason);
  });
});
