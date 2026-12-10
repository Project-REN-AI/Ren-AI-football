// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { type FakeIssue, runCli, serveFakeGitHub } from "../spec/fake-github";
import { AMENDMENT_MARKER } from "../spec/items";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));

const ISSUES: FakeIssue[] = [
  { number: 10, body: "**D1.** A.\n**D2.** B.", labels: ["spec"], subIssues: [11, 12, 13] },
  { number: 11, body: "- [ ] Entrega D1" },
  { number: 12, body: "- [ ] Entrega D2" },
  { number: 13, body: "- [ ] Entrega D1", state: "closed" },
];

async function amend(issues: readonly FakeIssue[], stdin: string, ...args: string[]) {
  const github = await serveFakeGitHub(issues);
  try {
    const result = await runCli(CLI, github.url, args, stdin);
    return { ...result, comments: (n: number) => github.issue(n).comments };
  } finally {
    await github.stop();
  }
}

describe("spec amend CLI", () => {
  it("comments on the spec and repeats it on every open ticket that cites the item", async () => {
    const { exitCode, output, comments } = await amend(ISSUES, "D1 passa a usar Redis.\n", "10");

    expect(exitCode).toBe(0);
    expect(comments(10)).toEqual([`${AMENDMENT_MARKER}\nD1 passa a usar Redis.`]);
    expect(comments(11)[0]).toContain("D1 passa a usar Redis.");
    expect(comments(12)).toEqual([]);
    expect(comments(13)).toEqual([]);
    expect(output).toContain("repeated on #11");
  });

  it("refuses an amendment that cites no item, and writes nothing", async () => {
    const { exitCode, output, comments } = await amend(ISSUES, "muda tudo", "10");

    expect(exitCode).toBe(1);
    expect(output).toContain("cites no spec item");
    expect(comments(10)).toEqual([]);
  });

  it("refuses an issue without the spec label", async () => {
    const { exitCode, output } = await amend(ISSUES, "D1 muda", "11");

    expect(exitCode).toBe(1);
    expect(output).toContain("#11 has no spec label");
  });
});
