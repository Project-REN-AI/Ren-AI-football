// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawn } from "node:child_process";
import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { fileURLToPath } from "node:url";
import { afterEach, describe, expect, it } from "vitest";

const probe = fileURLToPath(new URL("./observability/testing/export-one-span.ts", import.meta.url));
const defaultCollectorPort = 4318;

let collector: Server | undefined;

function startCollector(port: number): Promise<{ requests: string[]; port: number }> {
  const requests: string[] = [];
  const server = createServer((request, response) => {
    requests.push(`${request.method} ${request.url}`);
    response.end();
  });
  collector = server;
  return new Promise((resolve) => {
    server.listen(port, "127.0.0.1", () => {
      resolve({ requests, port: (server.address() as AddressInfo).port });
    });
  });
}

function runProbe(otel: Record<string, string>): Promise<number | null> {
  const env: NodeJS.ProcessEnv = { ...process.env };
  for (const name of Object.keys(env)) {
    if (name.startsWith("OTEL_") || name.startsWith("VERCEL")) delete env[name];
  }
  const child = spawn("bun", [probe], {
    env: { ...env, OTEL_BSP_SCHEDULE_DELAY: "10", ...otel },
    stdio: "ignore",
  });
  return new Promise((resolve) => child.on("exit", resolve));
}

describe("register", () => {
  afterEach(async () => {
    await new Promise((resolve) => collector?.close(resolve));
    collector = undefined;
  });

  it("exports nothing without an OTLP endpoint", async () => {
    const { requests } = await startCollector(defaultCollectorPort);

    expect(await runProbe({})).toBe(0);

    expect(requests).toEqual([]);
  });

  it("exports spans to the endpoint in OTEL_EXPORTER_OTLP_ENDPOINT", async () => {
    const { requests, port } = await startCollector(0);

    expect(await runProbe({ OTEL_EXPORTER_OTLP_ENDPOINT: `http://127.0.0.1:${port}` })).toBe(0);

    expect(requests).toEqual(["POST /v1/traces"]);
  });
});
