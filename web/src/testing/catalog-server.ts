// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";

export interface CannedResponse {
  readonly status: number;
  readonly body: unknown;
  readonly contentType?: string;
  readonly hang?: boolean;
}

/**
 * An in-process HTTP server standing in for the catalog API: it answers each request whose path and query equal a
 * key of the routes with that response, or never when the response hangs, and any other with a bare 404.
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
      if (canned.hang === true) return;
      const raw = typeof canned.body === "string" ? canned.body : JSON.stringify(canned.body);
      response.writeHead(canned.status, { "content-type": canned.contentType ?? defaultContentType(canned.status) });
      response.end(raw);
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
