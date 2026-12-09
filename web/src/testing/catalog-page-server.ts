// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup } from "@testing-library/react";
import { afterAll, afterEach, beforeAll } from "vitest";
import { type CatalogOperation, catalogExamples } from "./catalog-contract";
import { CatalogServer } from "./catalog-server";

/**
 * Starts a CatalogServer for the screens under test, points CATALOG_API_URL at it and, after each test, unmounts the
 * screen and forgets the answers. Returns a reader of the server once it has started.
 */
export function useCatalogServer(): () => CatalogServer {
  let server: CatalogServer | undefined;
  beforeAll(async () => {
    server = await CatalogServer.start();
    process.env["CATALOG_API_URL"] = server.baseUrl;
  });
  afterEach(() => {
    cleanup();
    server?.reset();
  });
  afterAll(async () => {
    delete process.env["CATALOG_API_URL"];
    await server?.stop();
  });
  return () => {
    if (server === undefined) throw new Error("the CatalogServer starts in beforeAll");
    return server;
  };
}

/** The body of the example `name` that contracts/catalog gives for `operation` with `status`. */
export function catalogExample(operation: CatalogOperation, name: string, status = 200): Record<string, unknown> {
  const found = catalogExamples(operation, status).find(([candidate]) => candidate === name);
  if (found === undefined) throw new Error(`contracts/catalog has no example ${name} for ${operation} ${status}`);
  return found[1] as Record<string, unknown>;
}
