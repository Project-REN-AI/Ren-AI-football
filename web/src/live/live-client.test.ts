// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { REPLAY_ID } from "../testing/live-fixtures";
import { LiveServer } from "../testing/live-server";
import { httpLiveClient, LIVE_TIMEOUTS_MILLISECONDS } from "./live-client";

const MATCH = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
const UNAVAILABLE = { ok: false, failure: { code: "common.dependency-unavailable" } };
const LONG = 60_000;
const { signal } = new AbortController();

let live: LiveServer;

beforeAll(async () => {
  live = await LiveServer.start({ origin: "http://localhost:3000" });
  live.hang("POST /replays");
  live.hang(`GET /replays/${REPLAY_ID}`);
});

afterAll(() => live.stop());

describe("httpLiveClient, when live does not answer", () => {
  it("waits 5 seconds, or 30 for the creation of a Replay, unless told otherwise", () => {
    expect(LIVE_TIMEOUTS_MILLISECONDS).toEqual({ call: 5000, creation: 30_000 });
  });

  it("gives up a creation by its own timeout", async () => {
    const client = httpLiveClient(live.baseUrl, { call: LONG, creation: 50 });

    expect(await client.createReplay(MATCH, signal)).toEqual(UNAVAILABLE);
  });

  it("gives up any other call by the timeout of the calls", async () => {
    const client = httpLiveClient(live.baseUrl, { call: 50, creation: LONG });

    expect(await client.getReplay(REPLAY_ID, signal)).toEqual(UNAVAILABLE);
  });
});
