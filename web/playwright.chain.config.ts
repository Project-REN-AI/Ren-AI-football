// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { defineConfig } from "@playwright/test";
import base from "./playwright.config";

export default defineConfig(base, { testDir: "e2e-chain", timeout: 240_000 });
