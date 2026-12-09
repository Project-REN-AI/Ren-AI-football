// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { defineConfig, devices } from "@playwright/test";

export default defineConfig({
  testDir: "e2e",
  testMatch: "**/*.e2e.ts",
  forbidOnly: true,
  retries: 0,
  reporter: "list",
  use: {
    baseURL: process.env["REN_FOOTBALL_WEB_URL"] ?? "http://127.0.0.1:3000",
    trace: "off",
  },
  projects: [{ name: "chromium", use: { ...devices["Desktop Chrome"] } }],
});
