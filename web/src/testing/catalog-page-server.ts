// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup } from "@testing-library/react";
import { afterAll, afterEach, beforeAll } from "vitest";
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
