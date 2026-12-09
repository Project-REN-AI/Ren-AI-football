// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";

export interface CannedResponse {
  readonly status: number;
  readonly body: unknown;
  readonly contentType?: string;
  readonly hang?: "before-headers" | "inside-body";
}

/**
 * An in-process HTTP server standing in for the catalog API: it answers each request whose path and query equal a
 * key of the routes with that response, hanging before its headers or inside its body when it says so, and any other
 * with a bare 404.
 */
export class CatalogServer {
  readonly #routes = new Map<string, CannedResponse>();
  readonly #server: Server;

  private constructor() {
    this.#server = createServer((request, response) => {
      const canned = this.#routes.get(request.url ?? "");
      if (canned === undefined) {
        response.writeHead(404).end();
        return;
      }
      if (canned.hang === "before-headers") return;
      const raw = typeof canned.body === "string" ? canned.body : JSON.stringify(canned.body);
      response.writeHead(canned.status, { "content-type": canned.contentType ?? defaultContentType(canned.status) });
      if (canned.hang === "inside-body") response.write(raw.slice(0, raw.length / 2));
      else response.end(raw);
    });
  }

  static async start(): Promise<CatalogServer> {
    const server = new CatalogServer();
    await new Promise<void>((resolve) => server.#server.listen(0, "127.0.0.1", resolve));
    return server;
  }

  get baseUrl(): string {
    const { port } = this.#server.address() as AddressInfo;
    return `http://127.0.0.1:${port}`;
  }

  answer(pathAndQuery: string, response: CannedResponse): void {
    this.#routes.set(pathAndQuery, response);
  }

  reset(): void {
    this.#routes.clear();
  }

  async stop(): Promise<void> {
    this.#server.closeAllConnections();
    await new Promise<void>((resolve, reject) => this.#server.close((error) => (error ? reject(error) : resolve())));
  }
}

function defaultContentType(status: number): string {
  return status < 400 ? "application/json" : "application/problem+json";
}
