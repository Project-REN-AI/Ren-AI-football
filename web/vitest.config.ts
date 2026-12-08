// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { defineConfig } from "vitest/config";

const integration = "**/*.integration.test.{ts,tsx}";
const architecture = "**/*.architecture.test.{ts,tsx}";
const notUnit = [integration, architecture];

export default defineConfig({
  test: {
    exclude: ["**/node_modules/**", "**/.next/**"],
    isolate: false,
    maxWorkers: 4,
    projects: [
      {
        extends: true,
        test: {
          name: "unit",
          include: ["**/*.test.ts"],
          exclude: notUnit,
        },
      },
      {
        extends: true,
        test: {
          name: "unit-dom",
          include: ["**/*.test.tsx"],
          exclude: notUnit,
          environment: "happy-dom",
        },
      },
      { extends: true, test: { name: "integration", include: [integration] } },
      { extends: true, test: { name: "architecture", include: [architecture] } },
      { extends: true, test: { name: "acceptance", include: ["acceptance/**/*.test.{ts,tsx}"] } },
    ],
  },
});
