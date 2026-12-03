// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { afterEach, describe, expect, it, vi } from "vitest";
import { logger } from "./logger";
import { captureStdoutJsonLines } from "./testing/capture-stdout";

describe("logger", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllEnvs();
  });

  it("writes one JSON line per event with the log contract fields and no trace outside a request", () => {
    const lines = captureStdoutJsonLines();

    logger.error("readiness check failed", { "db.system": "postgresql", attempts: 3 });

    expect(lines()).toEqual([
      {
        timestamp: expect.stringMatching(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/),
        level: "ERROR",
        message: "readiness check failed",
        service: "web",
        "db.system": "postgresql",
        attempts: 3,
      },
    ]);
  });

  it("keeps the contract fields when an attribute uses the same name", () => {
    const lines = captureStdoutJsonLines();

    logger.debug("starting", { level: "TRACE", service: "other", message: "spoofed" });

    expect(lines()).toEqual([expect.objectContaining({ level: "DEBUG", service: "web", message: "starting" })]);
  });

  it("names the service from OTEL_SERVICE_NAME when it is set", () => {
    vi.stubEnv("OTEL_SERVICE_NAME", "web-canary");
    const lines = captureStdoutJsonLines();

    logger.info("started");

    expect(lines()).toEqual([expect.objectContaining({ service: "web-canary" })]);
  });
});
