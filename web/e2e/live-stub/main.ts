// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { REPLAY_ID } from "../../src/testing/live-fixtures";
import { LiveServer, type LiveStream } from "../../src/testing/live-server";
import { MATCH_ID, SYNTHETIC_MATCH, syntheticReplay } from "./synthetic-match";

const USAGE = "usage: bun web/e2e/live-stub/main.ts <port> <web origin>";
const EVENT_INTERVAL_MILLISECONDS = 1000;

const [port, origin] = process.argv.slice(2);
if (port === undefined || !/^\d+$/.test(port) || origin === undefined) {
  console.error(USAGE);
  process.exit(2);
}

let played = 0;

function state(): "PLAYING" | "COMPLETED" {
  return played === SYNTHETIC_MATCH.length ? "COMPLETED" : "PLAYING";
}

function greet(stream: LiveStream): void {
  const scoreboard = SYNTHETIC_MATCH[played - 1]?.scoreboard ?? { home: 0, away: 0 };
  stream.send({ type: "SNAPSHOT", state: state(), scoreboard });
  for (const event of SYNTHETIC_MATCH.slice(stream.after, played)) stream.send({ type: "EVENT", ...event });
  console.log(`watched after ${stream.after}`);
}

const server = await LiveServer.start({ origin, port: Number(port), watched: greet });

function answerWhatWasPlayed(): void {
  const items = SYNTHETIC_MATCH.slice(0, played).map(({ event }) => event);
  server.answer(`GET /replays/${REPLAY_ID}`, syntheticReplay(state()));
  server.answer(`GET /replays/${REPLAY_ID}/events?from=1&limit=200`, { items });
}

function playNext(): void {
  const watching = server.streams.filter((stream) => !stream.closed);
  const next = SYNTHETIC_MATCH[played];
  if (next === undefined || watching.length === 0) return;
  played += 1;
  answerWhatWasPlayed();
  for (const stream of watching) {
    stream.send({ type: "EVENT", ...next });
    if (state() === "COMPLETED") stream.send({ type: "STATE", state: "COMPLETED" });
  }
}

server.answer(`GET /matches/${MATCH_ID}/replayability`, { replayable: true });
server.answer("POST /replays", syntheticReplay("PAUSED"));
answerWhatWasPlayed();
setInterval(playNext, EVENT_INTERVAL_MILLISECONDS);
console.log(`live-stub ready on ${server.baseUrl} for ${origin} (${SYNTHETIC_MATCH.length} events)`);
