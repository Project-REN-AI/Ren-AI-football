// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { type FakeIssue, runCli, serveFakeGitHub } from "../spec/fake-github";
import { OUT_OF_SCOPE_MARKER } from "../spec/items";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));
const SPEC_BODY = "**US1.** Quero A.\n**D1.** Decisão. Checagem: teste.\n**T1.** Teste de borda.";

async function coverage(issues: readonly FakeIssue[], ...args: string[]) {
  const github = await serveFakeGitHub(issues);
  try {
    return await runCli(CLI, github.url, args);
  } finally {
    await github.stop();
  }
}

function spec(extra: Partial<FakeIssue> = {}): FakeIssue {
  return { number: 10, body: SPEC_BODY, labels: ["spec"], subIssues: [11, 12], ...extra };
}

describe("ticket coverage CLI", () => {
  it("accepts a cut where every item lands in a ticket", async () => {
    const { exitCode, output } = await coverage(
      [spec(), { number: 11, body: "- [ ] Entrega US1 e D1" }, { number: 12, body: "- [ ] Prova T1" }],
      "10",
    );

    expect(exitCode).toBe(0);
    expect(output).toContain("ticket coverage: ok (3 items, 2 tickets, 0 out of scope)");
  });

  it("refuses the cut and names every item left over", async () => {
    const { exitCode, output } = await coverage([spec(), { number: 11, body: "- [ ] Entrega US1" }], "10");

    expect(exitCode).toBe(1);
    expect(output).toContain("2 item(s) in no ticket and not declared out of scope: D1, T1");
  });

  it("accepts an item declared out of scope on the spec", async () => {
    const { exitCode } = await coverage(
      [
        spec({ comments: [`${OUT_OF_SCOPE_MARKER}\nD1 e T1 ficam para depois.`] }),
        { number: 11, body: "- [ ] Entrega US1" },
      ],
      "10",
    );

    expect(exitCode).toBe(0);
  });

  it("refuses an issue without the spec label", async () => {
    const { exitCode, output } = await coverage([spec({ labels: [] })], "10");

    expect(exitCode).toBe(1);
    expect(output).toContain("#10 has no spec label");
  });

  it("refuses a spec with a duplicated id", async () => {
    const { exitCode, output } = await coverage([spec({ body: `${SPEC_BODY}\n**D1.** De novo.` })], "10");

    expect(exitCode).toBe(1);
    expect(output).toContain("duplicated ids: D1");
  });

  it("refuses a missing spec number", async () => {
    const { exitCode, output } = await coverage([spec()]);

    expect(exitCode).toBe(1);
    expect(output).toContain("usage: ticket-coverage");
  });
});
