// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { type FakeIssue, runCli, serveFakeGitHub } from "../spec/fake-github";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));

async function close(issues: readonly FakeIssue[], ...args: string[]) {
  const github = await serveFakeGitHub(issues);
  try {
    const result = await runCli(CLI, github.url, args);
    return { ...result, specState: github.issue(10).state };
  } finally {
    await github.stop();
  }
}

const spec: FakeIssue = { number: 10, body: "**D1.** A.", labels: ["spec"], subIssues: [11, 12] };

describe("spec close CLI", () => {
  it("closes the spec when its last ticket closes", async () => {
    const { exitCode, specState } = await close(
      [spec, { number: 11, body: "", state: "closed" }, { number: 12, body: "", state: "closed" }],
      "12",
    );

    expect(exitCode).toBe(0);
    expect(specState).toBe("closed");
  });

  it("keeps the spec open while a ticket is open", async () => {
    const { exitCode, output, specState } = await close(
      [spec, { number: 11, body: "", state: "closed" }, { number: 12, body: "" }],
      "11",
    );

    expect(exitCode).toBe(0);
    expect(specState).toBe("open");
    expect(output).toContain("#12 open");
  });

  it("does nothing for a ticket outside a spec", async () => {
    const { exitCode, output } = await close([spec, { number: 20, body: "", state: "closed" }], "20");

    expect(exitCode).toBe(0);
    expect(output).toContain("nothing to do");
  });
});
