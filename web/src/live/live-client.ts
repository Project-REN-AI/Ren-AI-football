// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Replay, ReplaySpeed } from "../domain/replay";
import type { Scoreboard } from "../domain/scoreboard";
import { type ApiResult, apiRequest, json } from "../http/api-request";
import { LIVE_BODIES, type MatchEventPage, type ReplayMessage } from "./live-body";

/** How long the browser waits for `live`: longer for the creation of a Replay, which reads the whole Match. */
export const LIVE_TIMEOUTS_MILLISECONDS = { call: 5000, creation: 30_000 };

const EVENTS_PER_PAGE = 200;

/** What a viewer asks of a Replay. */
export type ReplayCommand =
  | { readonly type: "pause" }
  | { readonly type: "resume" }
  | { readonly type: "end" }
  | { readonly type: "speed"; readonly speed: ReplaySpeed };

/** The part of the API of `live` the screens use, as contracts/live/openapi.yaml describes it. A signal that aborts during a call ends it. */
export interface LiveClient {
  getReplayability(match: string, signal: AbortSignal): Promise<ApiResult<{ readonly replayable: boolean }>>;
  createReplay(match: string, signal: AbortSignal): Promise<ApiResult<Replay>>;
  getReplay(replay: string, signal: AbortSignal): Promise<ApiResult<Replay>>;
  /** Answers the Replay after `command`. One that fails may still take effect, now or later. */
  command(replay: string, command: ReplayCommand, signal: AbortSignal): Promise<ApiResult<Replay>>;
  listEvents(replay: string, from: number, signal: AbortSignal): Promise<ApiResult<MatchEventPage>>;
  getScoreboard(replay: string, index: number, signal: AbortSignal): Promise<ApiResult<Scoreboard>>;
  /**
   * Opens the WebSocket of the Replay for the events after the index `after` and answers the code it closes with.
   * Nothing is delivered once the signal aborts.
   */
  watch(
    replay: string,
    after: number,
    options: { readonly signal: AbortSignal; readonly onMessage: (message: ReplayMessage) => void },
  ): Promise<number>;
}

function reportContractBreak(): void {
  console.error("an answer of live breaks the contract");
}

/**
 * A LiveClient at `baseUrl`, for the browser. Its calls fail as `apiRequest` does. A message that breaks the contract
 * is skipped, and it and any such body are reported on the console, without their content.
 */
export function httpLiveClient(baseUrl: string, timeouts = LIVE_TIMEOUTS_MILLISECONDS): LiveClient {
  const socketUrl = baseUrl.replace(/^http/, "ws");
  const options = (signal: AbortSignal) => ({
    signal,
    timeoutMilliseconds: timeouts.call,
    onContractBreak: reportContractBreak,
  });
  return {
    getReplayability: (match, signal) =>
      apiRequest(`${baseUrl}/matches/${match}/replayability`, LIVE_BODIES.Replayability, options(signal)),
    createReplay: (match, signal) =>
      apiRequest(`${baseUrl}/replays`, LIVE_BODIES.Replay, {
        ...options(signal),
        method: "POST",
        body: { match },
        timeoutMilliseconds: timeouts.creation,
      }),
    getReplay: (replay, signal) => apiRequest(`${baseUrl}/replays/${replay}`, LIVE_BODIES.Replay, options(signal)),
    command: (replay, command, signal) =>
      apiRequest(`${baseUrl}/replays/${replay}/${command.type}`, LIVE_BODIES.Replay, {
        ...options(signal),
        method: "POST",
        ...(command.type === "speed" ? { body: { speed: command.speed } } : {}),
      }),
    listEvents: (replay, from, signal) =>
      apiRequest(
        `${baseUrl}/replays/${replay}/events?from=${from}&limit=${EVENTS_PER_PAGE}`,
        LIVE_BODIES.MatchEventPage,
        options(signal),
      ),
    getScoreboard: (replay, index, signal) =>
      apiRequest(`${baseUrl}/replays/${replay}/scoreboard?index=${index}`, LIVE_BODIES.Scoreboard, options(signal)),
    watch: (replay, after, { signal, onMessage }) =>
      new Promise((resolve) => {
        const socket = new WebSocket(`${socketUrl}/replays/${replay}/stream?after=${after}`);
        const stop = () => socket.close();
        signal.addEventListener("abort", stop);
        socket.addEventListener("message", ({ data }: MessageEvent<unknown>) => {
          if (signal.aborted) return;
          const decoded = typeof data === "string" ? json(data) : null;
          const message = decoded === null ? null : LIVE_BODIES.ReplayMessage(decoded.body);
          if (message === null) reportContractBreak();
          else onMessage(message);
        });
        socket.addEventListener("close", ({ code }) => {
          signal.removeEventListener("abort", stop);
          resolve(code);
        });
      }),
  };
}
