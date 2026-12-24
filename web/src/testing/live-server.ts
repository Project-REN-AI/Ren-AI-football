// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { createServer, type IncomingMessage, type Server, type ServerResponse } from "node:http";
import type { AddressInfo } from "node:net";
import { json as jsonOf } from "node:stream/consumers";
import type { Duplex } from "node:stream";
import { type WebSocket, WebSocketServer } from "ws";
import { keepingContract, type LiveSchema, liveSchemaViolations } from "./live-contract";
import { problemBody } from "./problem-contract";

const LOOPBACK = "127.0.0.1";

const SCHEMAS: readonly (readonly [RegExp, LiveSchema])[] = [
  [/^GET \/matches\/[^/]+\/replayability$/, "Replayability"],
  [/^POST \/replays$/, "Replay"],
  [/^GET \/replays\/[^/]+$/, "Replay"],
  [/^GET \/replays\/[^/]+\/events\?/, "MatchEventPage"],
  [/^GET \/replays\/[^/]+\/scoreboard\?/, "Scoreboard"],
];

type Answer = { readonly status: number; readonly raw: string } | "hang";

/** One connection to the WebSocket of a Replay, seen from the server. */
export class LiveStream {
  readonly after: number;
  readonly replay: string;
  readonly received: string[] = [];
  readonly #socket: WebSocket;
  #closed = false;

  constructor(socket: WebSocket, url: URL) {
    this.#socket = socket;
    this.after = Number(url.searchParams.get("after"));
    this.replay = url.pathname.split("/")[2] ?? "";
    socket.on("message", (data: Buffer) => this.received.push(data.toString()));
    socket.on("close", () => (this.#closed = true));
  }

  get closed(): boolean {
    return this.#closed;
  }

  /** Sends one message, which must keep contracts/live. */
  send(message: unknown): void {
    this.sendRaw(JSON.stringify(keepingContract("ReplayMessage", message)));
  }

  sendRaw(data: string | Uint8Array): void {
    this.#socket.send(data);
  }

  close(code: number): void {
    this.#socket.close(code);
  }

  /** Cuts the connection without a closing handshake. */
  drop(): void {
    this.#socket.terminate();
  }
}

/**
 * An in-process server standing in for the API of `live`. It answers each request, by method, path and query, with
 * what the test gave it and any other with a bare 404. As the real one, it refuses any other
 * origin than `origin`, and a WebSocket without one.
 */
export class LiveServer {
  /** Every connection to a WebSocket so far, the oldest first. */
  readonly streams: LiveStream[] = [];
  /** The body of every `POST /replays` that kept contracts/live, the oldest first; any other body, or one not sent as JSON, gets a bare 400. */
  readonly creations: unknown[] = [];
  readonly #answers = new Map<string, Answer>();
  readonly #hanging = new Set<ServerResponse>();
  readonly #sockets = new WebSocketServer({ noServer: true });
  readonly #server: Server;
  readonly #origin: string;
  readonly #watched: (stream: LiveStream) => void;

  private constructor(origin: string, watched: (stream: LiveStream) => void) {
    this.#origin = origin;
    this.#watched = watched;
    this.#server = createServer((request, response) => void this.#respond(request, response));
    this.#server.on("upgrade", (request: IncomingMessage, socket: Duplex, head: Buffer) =>
      this.#upgrade(request, socket, head),
    );
  }

  /** Starts on `port`, or on any free one, for the browsers of `origin`, calling `watched` with each connection. */
  static async start({
    origin,
    port = 0,
    watched = () => undefined,
  }: {
    readonly origin: string;
    readonly port?: number;
    readonly watched?: (stream: LiveStream) => void;
  }): Promise<LiveServer> {
    const server = new LiveServer(origin, watched);
    await new Promise<void>((resolve, reject) => {
      server.#server.once("error", reject);
      server.#server.listen(port, LOOPBACK, resolve);
    });
    return server;
  }

  get baseUrl(): string {
    const { port } = this.#server.address() as AddressInfo;
    return `http://${LOOPBACK}:${port}`;
  }

  /** How many requests told to hang are still open. */
  get hanging(): number {
    return this.#hanging.size;
  }

  /** Answers `request`, such as `GET /replays/<id>`, with `body`, which must keep contracts/live. */
  answer(request: string, body: unknown): void {
    const schema = SCHEMAS.find(([pattern]) => pattern.test(request))?.[1];
    if (schema === undefined) throw new Error(`contracts/live has no operation ${request}`);
    const status = request.startsWith("POST") ? 201 : 200;
    this.#answers.set(request, { status, raw: JSON.stringify(keepingContract(schema, body)) });
  }

  /** Answers `request` with the Problem of `code` and `status`. */
  fail(request: string, status: number, code: string): void {
    this.#answers.set(request, {
      status,
      raw: JSON.stringify(keepingContract("Problem", problemBody(code, { status }))),
    });
  }

  answerRaw(request: string, status: number, raw: string): void {
    this.#answers.set(request, { status, raw });
  }

  /** Leaves `request` without an answer until `release`. */
  hang(request: string): void {
    this.#answers.set(request, "hang");
  }

  /** Answers every hanging request with the Scoreboard `body`. */
  release(body: unknown): void {
    const raw = JSON.stringify(keepingContract("Scoreboard", body));
    for (const response of this.#hanging) response.writeHead(200, { "content-type": "application/json" }).end(raw);
  }

  /** Forgets the answers, the creations and the connections, which it cuts. */
  reset(): void {
    this.#answers.clear();
    this.creations.length = 0;
    for (const stream of this.streams.splice(0)) stream.drop();
  }

  async stop(): Promise<void> {
    this.reset();
    this.#server.closeAllConnections();
    await new Promise<void>((resolve, reject) => this.#server.close((error) => (error ? reject(error) : resolve())));
  }

  async #respond(request: IncomingMessage, response: ServerResponse): Promise<void> {
    const { origin } = request.headers;
    if (!this.#knowsHost(request) || (origin !== undefined && origin !== this.#origin)) {
      response.writeHead(400).end();
      return;
    }
    if (origin !== undefined) response.setHeader("access-control-allow-origin", origin);
    if (request.method === "OPTIONS") {
      response
        .writeHead(204, { "access-control-allow-methods": "GET, POST", "access-control-allow-headers": "Content-Type" })
        .end();
      return;
    }
    const key = `${request.method} ${request.url}`;
    if (request.method === "POST" && !(await this.#acceptsCreation(request))) {
      response.writeHead(400).end();
      return;
    }
    const answer = this.#answers.get(key);
    if (answer === "hang") {
      this.#hanging.add(response);
      response.on("close", () => this.#hanging.delete(response));
      return;
    }
    if (answer === undefined) {
      response.writeHead(404).end();
      return;
    }
    const contentType = answer.status < 400 ? "application/json" : "application/problem+json";
    response.writeHead(answer.status, { "content-type": contentType }).end(answer.raw);
  }

  async #acceptsCreation(request: IncomingMessage): Promise<boolean> {
    if (request.headers["content-type"] !== "application/json") return false;
    const body = await jsonOf(request).catch(() => undefined);
    if (liveSchemaViolations("ReplayCreation", body).length > 0) return false;
    this.creations.push(body);
    return true;
  }

  #upgrade(request: IncomingMessage, socket: Duplex, head: Buffer): void {
    const url = new URL(request.url ?? "", this.baseUrl);
    const isStream = /^\/replays\/[^/]+\/stream$/.test(url.pathname);
    if (!isStream || !this.#knowsHost(request) || request.headers.origin !== this.#origin) {
      socket.end("HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n");
      return;
    }
    this.#sockets.handleUpgrade(request, socket, head, (webSocket) => {
      const stream = new LiveStream(webSocket, url);
      this.streams.push(stream);
      this.#watched(stream);
    });
  }

  #knowsHost({ headers }: IncomingMessage): boolean {
    const { port } = this.#server.address() as AddressInfo;
    return headers.host === `localhost:${port}` || headers.host === `${LOOPBACK}:${port}`;
  }
}
