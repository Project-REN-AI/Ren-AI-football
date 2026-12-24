// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup } from "@testing-library/react";
import { afterAll, afterEach, beforeAll } from "vitest";
import { LiveServer } from "./live-server";

/**
 * Starts a LiveServer for the screens under test, points LIVE_API_URL at it and, after each test, unmounts the
 * screen and forgets the answers. Returns a reader of the server once it has started.
 */
export function useLiveServer(): () => LiveServer {
  let server: LiveServer | undefined;
  beforeAll(async () => {
    server = await LiveServer.start({ origin: window.location.origin });
    process.env["LIVE_API_URL"] = server.baseUrl;
  });
  afterEach(() => {
    cleanup();
    server?.reset();
  });
  afterAll(async () => {
    delete process.env["LIVE_API_URL"];
    await server?.stop();
  });
  return () => {
    if (server === undefined) throw new Error("the LiveServer starts in beforeAll");
    return server;
  };
}
