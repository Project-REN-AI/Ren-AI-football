// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FakeTimer } from "../testing/fake-timer";
import { pass, REPLAY_ID, replayBody } from "../testing/live-fixtures";
import { LiveServer } from "../testing/live-server";
import { httpLiveClient } from "./live-client";
import { EMPTY_REPLAY_VIEW, followReplay, type ReplayControls } from "./replay-session";

const MATCH = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";

let live: LiveServer;
let left: AbortController;
let view = EMPTY_REPLAY_VIEW;

beforeEach(async () => {
  live = await LiveServer.start({ origin: "http://localhost:3000" });
  left = new AbortController();
  view = EMPTY_REPLAY_VIEW;
});

afterEach(async () => {
  left.abort();
  await live.stop();
});

async function followed(): Promise<ReplayControls> {
  live.host(replayBody(MATCH));
  live.answer(`GET /replays/${REPLAY_ID}/events?from=1&limit=200`, { items: [1, 2, 3].map((index) => pass(index)) });
  const controls = followReplay({
    client: httpLiveClient(live.baseUrl),
    timer: new FakeTimer(),
    replay: REPLAY_ID,
    match: MATCH,
    teams: { HOME: "Aurora", AWAY: "Boreal" },
    signal: left.signal,
    onChange: (next) => {
      view = next;
    },
  });
  await vi.waitFor(() => expect(view.latestIndex).toBe(3));
  return controls;
}

describe("followReplay, to choose the point shown", () => {
  it.each([
    [-1, 1],
    [0, 1],
    [1, 1],
    [2, 2],
    [3, null],
    [9, null],
  ])("takes the index %i as %s", async (index, rewoundTo) => {
    const controls = await followed();
    controls.goTo(index === 2 ? 1 : 2);

    controls.goTo(index);

    expect(view.rewoundTo).toBe(rewoundTo);
  });

  it("publishes nothing once left", async () => {
    const controls = await followed();
    controls.goTo(2);
    const last = view;

    left.abort();
    controls.goTo(1);
    controls.command({ type: "pause" });
    controls.returnToLive();

    expect(view).toBe(last);
  });
});
