// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { type FakeIssue, runCli, serveFakeGitHub } from "../spec/fake-github";
import { AMENDMENT_MARKER } from "../spec/items";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));

function world(ticket: Partial<FakeIssue> = {}, specComments: readonly string[] = []): FakeIssue[] {
  return [
    { number: 10, body: "**D1.** Decisão original.", labels: ["spec"], subIssues: [11], comments: specComments },
    { number: 11, body: "- [ ] Entrega D1", labels: ["ready-for-agent"], ...ticket },
  ];
}

async function claim(issues: readonly FakeIssue[], ...args: string[]) {
  const github = await serveFakeGitHub(issues);
  try {
    const result = await runCli(CLI, github.url, args);
    return { ...result, assignees: github.issue(Number(args[0])).assignees };
  } finally {
    await github.stop();
  }
}

describe("claim CLI", () => {
  it("assigns the ticket and prints it with the whole spec and its amendments", async () => {
    const { exitCode, output, assignees } = await claim(
      world({}, ["comentário solto", `${AMENDMENT_MARKER}\nEmenda: D1 passa a valer só no §4.`]),
      "11",
      "gabriotz",
    );

    expect(exitCode).toBe(0);
    expect(assignees).toEqual(["gabriotz"]);
    expect(output).toContain("- [ ] Entrega D1");
    expect(output).toContain("**D1.** Decisão original.");
    expect(output).toContain("D1 passa a valer só no §4.");
    expect(output).not.toContain("comentário solto");
  });

  it.each([
    ["an assigned ticket", world({ assignees: ["outra"] }), "11", "already assigned to outra"],
    ["a blocked ticket", world({ openBlockers: 2 }), "11", "2 open blocker(s)"],
    ["a closed ticket", world({ state: "closed" }), "11", "is closed"],
    ["the spec itself", world(), "10", "#10 is a spec"],
    ["a ticket outside a spec", [{ number: 11, body: "x" }], "11", "not a sub-issue of a spec issue"],
  ])("refuses %s without assigning it", async (_case, issues, number, reason) => {
    const { exitCode, output, assignees } = await claim(issues, number, "gabriotz");

    expect(exitCode).toBe(1);
    expect(output).toContain(reason);
    expect(assignees).toEqual(issues.find((issue) => issue.number === Number(number))?.assignees ?? []);
  });

  it("refuses a missing assignee", async () => {
    const { exitCode, output } = await claim(world(), "11");

    expect(exitCode).toBe(1);
    expect(output).toContain("usage: claim");
  });
});
