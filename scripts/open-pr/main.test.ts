// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { runCli, serveFakeGitHub } from "../spec/fake-github";
import { verdictMarker } from "../spec/verdict";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));
const HEAD = "a".repeat(40);
const OLD = "b".repeat(40);
const TITLE = "feat(catalog): serve teams (#11)";
const BODY = "## O que muda\n\nTimes.\n\nCloses #11\n";

async function openPr(comments: readonly string[], title = TITLE, body = BODY) {
  const github = await serveFakeGitHub({
    issues: [{ number: 11, body: "- [ ] Entrega D1", comments }],
    branches: { "feat/11-teams": HEAD },
  });
  const bodyFile = join(mkdtempSync(join(tmpdir(), "open-pr-")), "body.md");
  writeFileSync(bodyFile, body);
  try {
    const args = ["--ticket", "11", "--title", title, "--body-file", bodyFile, "--head", "feat/11-teams"];
    return { ...(await runCli(CLI, github.url, args)), pulls: github.pulls };
  } finally {
    await github.stop();
  }
}

describe("open pr CLI", () => {
  it("opens the pull request into develop when the last verdict is clean for the branch head", async () => {
    const { exitCode, output, pulls } = await openPr([
      `${verdictMarker("devolve", OLD)}\n- R1-1 origem=ticket falta teste`,
      verdictMarker("limpo", HEAD),
    ]);

    expect(exitCode).toBe(0);
    expect(output).toContain("open pr: ok");
    expect(pulls).toEqual([{ title: TITLE, body: BODY, head: "feat/11-teams", base: "develop" }]);
  });

  it.each([
    ["no verdict", [], "has no reviewer verdict"],
    ["a returning verdict", [`${verdictMarker("devolve", HEAD)}\n- R1-1 origem=spec x`], "returns 1 finding(s)"],
    ["a clean verdict for an older head", [verdictMarker("limpo", OLD)], "review the new head"],
  ])("refuses %s without opening anything", async (_case, comments, reason) => {
    const { exitCode, output, pulls } = await openPr(comments);

    expect(exitCode).toBe(1);
    expect(output).toContain(reason);
    expect(pulls).toEqual([]);
  });

  it.each([
    ["feat: serve teams (#11)", "type(scope): subject (#11)"],
    ["feat(catalog): serve teams", "type(scope): subject (#11)"],
    ["feat(catalog): serve teams (#12)", "cites #12, not #11"],
  ])("refuses the title %j", async (title, reason) => {
    const { exitCode, output } = await openPr([verdictMarker("limpo", HEAD)], title);

    expect(exitCode).toBe(1);
    expect(output).toContain(reason);
  });

  it("refuses a body without Closes #n", async () => {
    const { exitCode, output } = await openPr([verdictMarker("limpo", HEAD)], TITLE, "Fixes #11");

    expect(exitCode).toBe(1);
    expect(output).toContain("no line Closes #11");
  });
});
