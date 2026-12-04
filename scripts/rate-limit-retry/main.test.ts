// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { mkdtempSync, readFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));

const MAVEN_429 =
  "Could not transfer artifact org.springframework.boot:spring-boot-starter-actuator:pom:4.2.0 from/to central (https://repo.maven.apache.org/maven2): HTTP Status: 429";
const OSV_429 =
  "API query failed: Maven registry https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-starter-parent/4.2.0/spring-boot-starter-parent-4.2.0.pom query status: 429";

function fakeCommandCountingRuns(steps: readonly { line: string; exit: number }[]): {
  argv: string[];
  runs: () => number;
} {
  const dir = mkdtempSync(join(tmpdir(), "rate-limit-retry-"));
  const counter = join(dir, "runs");
  const cases = steps
    .map(({ line, exit }, index) => {
      const pattern = index === steps.length - 1 ? "*" : String(index + 1);
      return `${pattern}) echo ${JSON.stringify(line)}; exit ${exit} ;;`;
    })
    .join("\n");
  const script = `n=$(( $(cat ${JSON.stringify(counter)} 2>/dev/null || echo 0) + 1 ))
echo "$n" > ${JSON.stringify(counter)}
case "$n" in
${cases}
esac`;
  return {
    argv: ["sh", "-c", script],
    runs: () => {
      try {
        return Number(readFileSync(counter, "utf8").trim());
      } catch {
        return 0;
      }
    },
  };
}

function runRetry(...args: string[]): { exitCode: number | null; output: string } {
  const result = spawnSync("bun", [CLI, ...args], { encoding: "utf8" });
  return { exitCode: result.status, output: result.stdout + result.stderr };
}

function runRetryIntoSlowReader(script: string, ...args: string[]): { exitCode: number | null; output: string } {
  const wrapper = [CLI, ...args, "--", "sh", "-c", script].map((arg) => `'${arg.replaceAll("'", "'\\''")}'`).join(" ");
  const result = spawnSync("sh", ["-c", `bun ${wrapper} | (sleep 0.3; cat)`], {
    encoding: "utf8",
    maxBuffer: 16 * 1024 * 1024,
  });
  return { exitCode: result.status, output: result.stdout };
}

describe("rate limit retry CLI", () => {
  it("runs a passing command once and passes its output through", () => {
    const command = fakeCommandCountingRuns([{ line: "BUILD SUCCESS", exit: 0 }]);

    const { exitCode, output } = runRetry("--attempts", "3", "--delay", "0", "--", ...command.argv);

    expect(exitCode).toBe(0);
    expect(command.runs()).toBe(1);
    expect(output).toContain("BUILD SUCCESS");
  });

  it.each([
    ["Maven", MAVEN_429],
    ["osv-scanner", OSV_429],
  ])("reruns a command that %s failed with HTTP 429 until it passes", (_tool, line) => {
    const command = fakeCommandCountingRuns([
      { line, exit: 127 },
      { line, exit: 127 },
      { line: "scanned", exit: 0 },
    ]);

    const { exitCode, output } = runRetry("--attempts", "3", "--delay", "0", "--", ...command.argv);

    expect(exitCode).toBe(0);
    expect(command.runs()).toBe(3);
    expect(output).toContain("HTTP 429 on attempt 1 of 3");
    expect(output).toContain("HTTP 429 on attempt 2 of 3");
    expect(output).not.toContain("::error");
  });

  it("gives up after the last attempt with an error annotation and exit 75, outside every check's failing codes", () => {
    const command = fakeCommandCountingRuns([{ line: MAVEN_429, exit: 1 }]);

    const { exitCode, output } = runRetry("--attempts", "2", "--delay", "0", "--", ...command.argv);

    expect(exitCode).toBe(75);
    expect(command.runs()).toBe(2);
    expect(output).toMatch(/^::error title=HTTP 429 rate limit::.*infrastructure failure.*$/m);
  });

  it("does not rerun a failure that is not HTTP 429", () => {
    const command = fakeCommandCountingRuns([{ line: "[ERROR] COMPILATION ERROR", exit: 1 }]);

    const { exitCode, output } = runRetry("--attempts", "3", "--delay", "0", "--", ...command.argv);

    expect(exitCode).toBe(1);
    expect(command.runs()).toBe(1);
    expect(output).not.toContain("::error");
  });

  it("reruns osv-scanner when it exits 1 with findings but left a pom unresolved by HTTP 429", () => {
    const command = fakeCommandCountingRuns([
      { line: OSV_429, exit: 1 },
      { line: "found vulnerabilities", exit: 1 },
    ]);

    const { exitCode } = runRetry("--attempts", "3", "--delay", "0", "--", ...command.argv);

    expect(exitCode).toBe(1);
    expect(command.runs()).toBe(2);
  });

  it.each([
    "expected status code 429 but was 200",
    "RateLimitTest > rejects burst: status: 429",
    "GET https://repo.maven.apache.org/maven2/x.pom: HTTP 429",
  ])("does not rerun a failure whose 429 is not a Maven registry transfer: %j", (line) => {
    const command = fakeCommandCountingRuns([{ line, exit: 1 }]);

    const { exitCode, output } = runRetry("--attempts", "3", "--delay", "0", "--", ...command.argv);

    expect(exitCode).toBe(1);
    expect(command.runs()).toBe(1);
    expect(output).not.toContain("::error");
  });

  it("waits --delay seconds times the attempt number before each rerun", () => {
    const command = fakeCommandCountingRuns([
      { line: OSV_429, exit: 127 },
      { line: "scanned", exit: 0 },
    ]);

    const started = Date.now();
    const { exitCode, output } = runRetry("--attempts", "2", "--delay", "1", "--", ...command.argv);

    expect(exitCode).toBe(0);
    expect(Date.now() - started).toBeGreaterThanOrEqual(1000);
    expect(output).toContain("retrying in 1 s");
  });

  it("passes the whole output through to a slow reader before exiting", () => {
    const { exitCode, output } = runRetryIntoSlowReader(
      "head -c 300000 /dev/zero | tr '\\0' x; echo; echo TAIL; exit 1",
      "--attempts",
      "1",
    );

    expect(exitCode).toBe(0);
    expect(output.length).toBeGreaterThan(300000);
    expect(output.trimEnd().endsWith("TAIL")).toBe(true);
  });

  it("starts the error annotation on its own line after a partial output line", () => {
    const { output } = runRetryIntoSlowReader(
      `echo ${JSON.stringify(MAVEN_429)}; head -c 70000 /dev/zero | tr '\\0' x; exit 1`,
      "--attempts",
      "1",
    );

    expect(output).toMatch(/^::error title=HTTP 429 rate limit::/m);
  });

  it.each([[[]], [["--attempts", "0", "--", "true"]], [["--attempts", "3"]], [["--delay", "-1", "--", "true"]]])(
    "rejects bad arguments %j",
    (args) => {
      const { exitCode, output } = runRetry(...args);

      expect(exitCode).toBe(1);
      expect(output).toContain("usage: rate-limit-retry");
    },
  );
});
