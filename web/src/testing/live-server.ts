// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { createServer, type IncomingMessage, type Server, type ServerResponse } from "node:http";
import type { AddressInfo } from "node:net";
import { json as jsonOf } from "node:stream/consumers";
import type { Duplex } from "node:stream";
import { type WebSocket, WebSocketServer } from "ws";
import { isOver, type Replay } from "../domain/replay";
import { keepingContract, type LiveSchema, liveSchemaViolations } from "./live-contract";
import { problemBody } from "./problem-contract";

const LOOPBACK = "127.0.0.1";

const CREATION = "POST /replays";
const COMMAND = /^POST \/replays\/([^/]+)\/(pause|resume|end|speed)$/;

const SCHEMAS: readonly (readonly [RegExp, LiveSchema])[] = [
  [/^GET \/matches\/[^/]+\/replayability$/, "Replayability"],
  [/^POST \/replays$/, "Replay"],
  [/^GET \/replays\/[^/]+$/, "Replay"],
  [COMMAND, "Replay"],
  [/^GET \/replays\/[^/]+\/events\?/, "MatchEventPage"],
  [/^GET \/replays\/[^/]+\/scoreboard\?/, "Scoreboard"],
];

interface Answer {
  readonly status: number;
  readonly raw: string;
}

type Command = "pause" | "resume" | "end" | "speed";

function answerOf(request: string, body: unknown): Answer {
  const schema = SCHEMAS.find(([pattern]) => pattern.test(request))?.[1];
  if (schema === undefined) throw new Error(`contracts/live has no operation ${request}`);
  return { status: request === CREATION ? 201 : 200, raw: JSON.stringify(keepingContract(schema, body)) };
}

function problemOf(status: number, code: string): Answer {
  return { status, raw: JSON.stringify(keepingContract("Problem", problemBody(code, { status }))) };
}

function reply(response: ServerResponse, { status, raw }: Answer): void {
  const contentType = status < 400 ? "application/json" : "application/problem+json";
  response.writeHead(status, { "content-type": contentType }).end(raw);
}

function change(command: Command, body: unknown, watched: boolean): Partial<Replay> {
  switch (command) {
    case "pause":
      return { state: "PAUSED" };
    case "resume":
      return { state: watched ? "PLAYING" : "PAUSED" };
    case "end":
      return { state: "ENDED" };
    case "speed":
      return body as Pick<Replay, "speed">;
  }
}

async function jsonBody(request: IncomingMessage): Promise<unknown> {
  if (request.headers["content-type"] !== "application/json") return undefined;
  return jsonOf(request).catch(() => undefined);
}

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
 * what the test gave it or, without that, as the Replays it hosts. Of a Replay it does not host, a command gets
 * `live.replay-not-found`; anything else gets a bare 404. As the real one, it refuses any other origin than `origin`,
 * and a WebSocket without one.
 */
export class LiveServer {
  /** Every connection to a WebSocket so far, the oldest first. */
  readonly streams: LiveStream[] = [];
  /** The body of every `POST /replays` that kept contracts/live, the oldest first; any other body, or one not sent as JSON, gets a bare 400. */
  readonly creations: unknown[] = [];
  readonly #answers = new Map<string, Answer | "hang">();
  readonly #hosted = new Map<string, Replay>();
  readonly #hanging = new Map<ServerResponse, string>();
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
    this.#answers.set(request, answerOf(request, body));
  }

  /** Answers `request` with the Problem of `code` and `status`. */
  fail(request: string, status: number, code: string): void {
    this.#answers.set(request, problemOf(status, code));
  }

  answerRaw(request: string, status: number, raw: string): void {
    this.#answers.set(request, { status, raw });
  }

  /** Leaves `request` without an answer until `release`. */
  hang(request: string): void {
    this.#answers.set(request, "hang");
  }

  /** Answers the oldest hanging `request` with `body`, which must keep contracts/live. */
  release(request: string, body: unknown): void {
    const [response] = [...this.#hanging].find(([, asked]) => asked === request) ?? [];
    if (response === undefined) throw new Error(`no ${request} hangs`);
    this.#hanging.delete(response);
    reply(response, answerOf(request, body));
  }

  /**
   * Keeps the Replay `body`, which must keep contracts/live, in the place of any other of its id. The commands change
   * it as the real service does, and the streams of it open by then are told of each new state.
   */
  host(body: unknown): void {
    const replay = keepingContract("Replay", body) as Replay;
    this.#hosted.set(replay.id, replay);
  }

  /** The Replay `id`, as `host` and the commands since then left it. */
  hosted(id: string): Replay {
    const replay = this.#hosted.get(id);
    if (replay === undefined) throw new Error(`no Replay ${id} is hosted`);
    return replay;
  }

  /** Forgets the answers, the Replays, the creations and the connections, which it cuts. */
  reset(): void {
    this.#answers.clear();
    this.#hosted.clear();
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
    const body = await jsonBody(request);
    if (!this.#accepts(key, body)) {
      response.writeHead(400).end();
      return;
    }
    const answer = this.#answers.get(key) ?? this.#answerAsHost(key, body);
    if (answer === "hang") {
      this.#hanging.set(response, key);
      response.on("close", () => this.#hanging.delete(response));
      return;
    }
    if (answer === undefined) response.writeHead(404).end();
    else reply(response, answer);
  }

  #accepts(request: string, body: unknown): boolean {
    if (request.endsWith("/speed")) return liveSchemaViolations("ReplaySpeedChange", body).length === 0;
    if (request !== CREATION) return true;
    if (liveSchemaViolations("ReplayCreation", body).length > 0) return false;
    this.creations.push(body);
    return true;
  }

  #answerAsHost(request: string, body: unknown): Answer | undefined {
    const [, commanded, command] = COMMAND.exec(request) ?? [];
    if (commanded === undefined) {
      const read = this.#hosted.get(/^GET \/replays\/([^/]+)$/.exec(request)?.[1] ?? "");
      return read === undefined ? undefined : answerOf(request, read);
    }
    const replay = this.#hosted.get(commanded);
    if (replay === undefined) return problemOf(404, "live.replay-not-found");
    if (isOver(replay.state)) return problemOf(409, "live.replay-not-active");
    const watching = this.streams.filter((stream) => stream.replay === commanded && !stream.closed);
    const obeyed = { ...replay, ...change(command as Command, body, watching.length > 0) };
    this.host(obeyed);
    if (obeyed.state !== replay.state)
      for (const stream of watching) stream.send({ type: "STATE", state: obeyed.state });
    return answerOf(request, obeyed);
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
