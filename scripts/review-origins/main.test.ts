// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { runCli, serveFakeGitHub } from "../spec/fake-github";
import { verdictMarker } from "../spec/verdict";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));
const SHA = "c".repeat(40);

describe("review origins CLI", () => {
  it("counts the origin of every finding across the tickets' verdicts", async () => {
    const github = await serveFakeGitHub([
      {
        number: 11,
        body: "",
        comments: [
          `${verdictMarker("devolve", SHA)}\n- R1-1 origem=ticket a\n- R1-2 origem=spec b`,
          "- R9-9 origem=codigo fora de veredito",
          verdictMarker("limpo", SHA),
        ],
      },
      { number: 12, body: "", comments: [`${verdictMarker("devolve", SHA)}\n- R1-1 origem=codigo c`] },
    ]);
    try {
      const { exitCode, output } = await runCli(CLI, github.url, ["11", "12"]);

      expect(exitCode).toBe(0);
      expect(output).toContain("2 ticket(s), 3 verdict(s)");
      expect(output).toMatch(/ticket: 1\n\s+spec: 1\n\s+codigo: 1/);
    } finally {
      await github.stop();
    }
  });

  it("refuses no ticket", async () => {
    const github = await serveFakeGitHub([]);
    try {
      expect((await runCli(CLI, github.url, [])).exitCode).toBe(1);
    } finally {
      await github.stop();
    }
  });
});
