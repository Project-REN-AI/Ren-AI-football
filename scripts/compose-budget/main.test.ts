// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";

const CLI = fileURLToPath(new URL("./main.ts", import.meta.url));
const DIGEST = `@sha256:${"0".repeat(64)}`;

function runComposeBudget(files: Readonly<Record<string, string>>): { exitCode: number | null; output: string } {
  const project = mkdtempSync(join(tmpdir(), "compose-budget-"));
  try {
    for (const [name, content] of Object.entries(files)) writeFileSync(join(project, name), content);
    const result = spawnSync("bun", [CLI, project], { encoding: "utf8" });
    return { exitCode: result.status, output: result.stdout + result.stderr };
  } finally {
    rmSync(project, { recursive: true, force: true });
  }
}

describe("compose budget CLI", { timeout: 30_000 }, () => {
  it("passes when every profile fits in 10 GB, counting services without profiles in each one", () => {
    const { exitCode, output } = runComposeBudget({
      "compose.yaml": `
services:
  postgres:
    image: postgres:18${DIGEST}
    mem_limit: 1g
  api:
    image: ren-football/api${DIGEST}
    mem_limit: 6g
    profiles: [api]
  ingest:
    image: ren-football/ingest${DIGEST}
    mem_limit: 512m
    profiles: [ingest, api]
`,
    });

    expect(exitCode).toBe(0);
    expect(output).toContain("compose budget: ok");
    expect(output).toContain("(no profile): 1.00 GB of 10.00 GB");
    expect(output).toContain("api: 7.50 GB of 10.00 GB");
    expect(output).toContain("ingest: 1.50 GB of 10.00 GB");
  });

  it("passes the skeleton with no services", () => {
    const { exitCode, output } = runComposeBudget({ "compose.yaml": "name: ren-football\nservices: {}\n" });

    expect(exitCode).toBe(0);
    expect(output).toContain("compose budget: ok");
  });

  it("passes a profile at exactly 10 GB", () => {
    const { exitCode, output } = runComposeBudget({
      "compose.yaml": `
services:
  model:
    image: ren-football/model${DIGEST}
    mem_limit: 10GiB
    profiles: [ml]
`,
    });

    expect(exitCode).toBe(0);
    expect(output).toContain("ml: 10.00 GB of 10.00 GB");
  });

  it("fails and names the profile whose services add up to more than 10 GB", () => {
    const { exitCode, output } = runComposeBudget({
      "compose.yaml": `
services:
  postgres:
    image: postgres:18${DIGEST}
    mem_limit: 2g
  model:
    image: ren-football/model${DIGEST}
    mem_limit: 8704m
    profiles: [ml]
  api:
    image: ren-football/api${DIGEST}
    mem_limit: 1g
    profiles: [api]
`,
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("compose budget: fail");
    expect(output).toContain("profile ml: 10.50 GB exceeds 10.00 GB");
    expect(output).not.toContain("profile api:");
  });

  it("counts the override file that Compose merges on its own", () => {
    const { exitCode, output } = runComposeBudget({
      "compose.yaml": `services:\n  postgres:\n    image: postgres:18${DIGEST}\n    mem_limit: 1g\n`,
      "compose.override.yaml": "services:\n  postgres:\n    mem_limit: 12g\n",
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("profile (no profile): 12.00 GB exceeds 10.00 GB");
  });

  it("fails and names the service that declares no mem_limit", () => {
    const { exitCode, output } = runComposeBudget({
      "compose.yaml": `
services:
  postgres:
    image: postgres:18${DIGEST}
    mem_limit: 1g
  redis:
    image: redis:8${DIGEST}
    profiles: [cache]
`,
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("compose budget: fail");
    expect(output).toContain("service redis: no mem_limit");
    expect(output).not.toContain("service postgres:");
  });

  it("fails a mem_limit of zero, which Docker reads as no limit", () => {
    const { exitCode, output } = runComposeBudget({
      "compose.yaml": `services:\n  redis:\n    image: redis:8${DIGEST}\n    mem_limit: "0"\n`,
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("service redis: no mem_limit");
  });

  it("fails and names the service whose image has no digest, saying how to pin it", () => {
    const { exitCode, output } = runComposeBudget({
      "compose.yaml": `
services:
  postgres:
    image: postgres:18-alpine
    mem_limit: 256m
  redis:
    image: redis:8${DIGEST}
    mem_limit: 128m
`,
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("compose budget: fail");
    expect(output).toContain(
      "service postgres: image postgres:18-alpine has no @sha256: digest; pin it as postgres:18-alpine@sha256:<digest> (docker buildx imagetools inspect postgres:18-alpine)",
    );
    expect(output).not.toContain("service redis:");
  });

  it("passes an image pinned by digest and a service built from a Dockerfile", () => {
    const { exitCode, output } = runComposeBudget({
      "compose.yaml": `
services:
  postgres:
    image: postgres:18-alpine${DIGEST}
    mem_limit: 256m
  api:
    build: .
    mem_limit: 128m
`,
      Dockerfile: "FROM scratch\n",
    });

    expect(exitCode).toBe(0);
    expect(output).toContain("compose budget: ok");
  });

  it("fails an image whose digest is not a full sha256", () => {
    const { exitCode, output } = runComposeBudget({
      "compose.yaml": "services:\n  postgres:\n    image: postgres@sha256:abc\n    mem_limit: 256m\n",
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("service postgres: image postgres@sha256:abc has no @sha256: digest");
  });

  it("passes the local tag of a service built from a Dockerfile", () => {
    const { exitCode, output } = runComposeBudget({
      "compose.yaml": "services:\n  api:\n    build: .\n    image: ren-football/api:dev\n    mem_limit: 128m\n",
      Dockerfile: "FROM scratch\n",
    });

    expect(exitCode).toBe(0);
    expect(output).toContain("compose budget: ok");
  });

  it("fails when Compose rejects the file", () => {
    const { exitCode, output } = runComposeBudget({
      "compose.yaml": `services:\n  redis:\n    image: redis:8${DIGEST}\n    mem_limit: lots\n`,
    });

    expect(exitCode).toBe(1);
    expect(output).toContain("compose budget: fail");
    expect(output).toContain("docker compose config");
  });
});
