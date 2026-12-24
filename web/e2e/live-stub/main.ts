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

function greet(stream: LiveStream): void {
  const scoreboard = SYNTHETIC_MATCH[played - 1]?.scoreboard ?? { home: 0, away: 0 };
  stream.send({ type: "SNAPSHOT", state: server.hosted(REPLAY_ID).state, scoreboard, missingEvents: 0 });
  for (const event of SYNTHETIC_MATCH.slice(stream.after, played)) stream.send({ type: "EVENT", ...event });
  stream.send({ type: "GAP", missingEvents: 0 });
  console.log(`watched after ${stream.after}`);
}

const server = await LiveServer.start({ origin, port: Number(port), watched: greet });

function answerWhatWasPlayed(): void {
  const items = SYNTHETIC_MATCH.slice(0, played).map(({ event }) => event);
  server.answer(`GET /replays/${REPLAY_ID}/events?from=1&limit=200`, { items });
  for (const [position, { scoreboard }] of SYNTHETIC_MATCH.slice(0, played).entries()) {
    const index = position + 1;
    server.answer(`GET /replays/${REPLAY_ID}/scoreboard?index=${index}`, { index, ...scoreboard });
  }
}

function playNext(): void {
  const replay = server.hosted(REPLAY_ID);
  const watching = server.streams.filter((stream) => !stream.closed);
  const next = SYNTHETIC_MATCH[played];
  if (next === undefined || replay.state !== "PLAYING" || watching.length === 0) return;
  played += 1;
  answerWhatWasPlayed();
  const completed = played === SYNTHETIC_MATCH.length;
  if (completed) server.host({ ...replay, state: "COMPLETED" });
  for (const stream of watching) {
    stream.send({ type: "EVENT", ...next });
    if (completed) stream.send({ type: "STATE", state: "COMPLETED" });
  }
}

function play(): void {
  playNext();
  setTimeout(play, EVENT_INTERVAL_MILLISECONDS / server.hosted(REPLAY_ID).speed);
}

server.answer(`GET /matches/${MATCH_ID}/replayability`, { replayable: true });
server.answer("POST /replays", syntheticReplay("PAUSED"));
server.host(syntheticReplay("PLAYING"));
answerWhatWasPlayed();
play();
console.log(`live-stub ready on ${server.baseUrl} for ${origin} (${SYNTHETIC_MATCH.length} events)`);
