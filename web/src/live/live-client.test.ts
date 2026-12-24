// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { REPLAY_ID, replayBody } from "../testing/live-fixtures";
import { LiveServer } from "../testing/live-server";
import { httpLiveClient, LIVE_TIMEOUTS_MILLISECONDS } from "./live-client";

const MATCH = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
const UNAVAILABLE = { ok: false, failure: { code: "common.dependency-unavailable" } };
const LONG = 60_000;
const { signal } = new AbortController();

let live: LiveServer;

beforeEach(async () => {
  live = await LiveServer.start({ origin: "http://localhost:3000" });
});

afterEach(() => live.stop());

describe("httpLiveClient, to command a Replay", () => {
  it.each([
    [{ type: "pause" }, { state: "PAUSED" }],
    [{ type: "end" }, { state: "ENDED" }],
    [{ type: "speed", speed: 30 }, { speed: 30 }],
  ] as const)("sends %j and answers the Replay after it", async (command, change) => {
    live.host(replayBody(MATCH));

    const answer = await httpLiveClient(live.baseUrl).command(REPLAY_ID, command, signal);

    expect(answer).toEqual({ ok: true, value: replayBody(MATCH, change) });
    expect(live.hosted(REPLAY_ID)).toEqual(replayBody(MATCH, change));
  });

  it("resumes a Replay that nobody watches, which stays PAUSED", async () => {
    live.host(replayBody(MATCH, { state: "PAUSED" }));

    const answer = await httpLiveClient(live.baseUrl).command(REPLAY_ID, { type: "resume" }, signal);

    expect(answer).toEqual({ ok: true, value: replayBody(MATCH, { state: "PAUSED" }) });
  });

  it.each([
    ["is over", () => live.host(replayBody(MATCH, { state: "ENDED" })), "live.replay-not-active"],
    ["does not exist", () => undefined, "live.replay-not-found"],
  ])("fails when the Replay %s", async (_which, prepare, code) => {
    prepare();

    const answer = await httpLiveClient(live.baseUrl).command(REPLAY_ID, { type: "pause" }, signal);

    expect(answer).toMatchObject({ ok: false, failure: { code } });
  });
});

describe("httpLiveClient, when live does not answer", () => {
  it("waits 5 seconds, or 30 for the creation of a Replay, unless told otherwise", () => {
    expect(LIVE_TIMEOUTS_MILLISECONDS).toEqual({ call: 5000, creation: 30_000 });
  });

  it("gives up a creation by its own timeout", async () => {
    live.hang("POST /replays");
    const client = httpLiveClient(live.baseUrl, { call: LONG, creation: 50 });

    expect(await client.createReplay(MATCH, signal)).toEqual(UNAVAILABLE);
  });

  it("gives up any other call by the timeout of the calls", async () => {
    live.hang(`GET /replays/${REPLAY_ID}`);
    const client = httpLiveClient(live.baseUrl, { call: 50, creation: LONG });

    expect(await client.getReplay(REPLAY_ID, signal)).toEqual(UNAVAILABLE);
  });
});
