// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import { SystemTimer, type Timer } from "../../clock/timer";
import type { TeamNamesBySide } from "../../domain/key-moment";
import { ID } from "../../http/contract-reader";
import { httpLiveClient } from "../../live/live-client";
import {
  EMPTY_REPLAY_VIEW,
  followReplay,
  INERT_REPLAY_CONTROLS,
  REPLAY_NOT_FOUND,
  type ReplayControls,
} from "../../live/replay-session";
import { FailureAlert } from "../ui/failure-alert";
import { ReplayPanel } from "./replay-panel";

const SYSTEM_TIMER = new SystemTimer();

interface ReplayScreenProps {
  readonly liveUrl: string;
  readonly match: string;
  readonly homeTeam: string;
  readonly awayTeam: string;
  readonly timer?: Timer;
}

function useHash(): string | null {
  const [hash, setHash] = useState<string | null>(null);
  useEffect(() => {
    const read = () => setHash(window.location.hash.slice(1));
    read();
    window.addEventListener("hashchange", read);
    return () => window.removeEventListener("hashchange", read);
  }, []);
  return hash;
}

function useTeams({ homeTeam, awayTeam }: ReplayScreenProps): TeamNamesBySide {
  return useMemo(() => ({ HOME: homeTeam, AWAY: awayTeam }), [homeTeam, awayTeam]);
}

function FollowedReplay({ replay, ...props }: ReplayScreenProps & { readonly replay: string }) {
  const { liveUrl, match, timer = SYSTEM_TIMER } = props;
  const teams = useTeams(props);
  const [view, setView] = useState(EMPTY_REPLAY_VIEW);
  const followed = useRef(INERT_REPLAY_CONTROLS);

  useEffect(() => {
    const controller = new AbortController();
    followed.current = followReplay({
      client: httpLiveClient(liveUrl),
      timer,
      replay,
      match,
      teams,
      signal: controller.signal,
      onChange: setView,
    });
    return () => controller.abort();
  }, [liveUrl, match, replay, teams, timer]);

  const controls: ReplayControls = {
    command: (command) => followed.current.command(command),
    goTo: (index) => followed.current.goTo(index),
    returnToLive: () => followed.current.returnToLive(),
  };
  return <ReplayPanel view={view} controls={controls} teams={teams} />;
}

/**
 * The Replay whose id is in the fragment of the address, as it plays. A fragment that holds no id, or that of a Replay
 * of another Match, is a Replay not found.
 */
export function ReplayScreen(props: ReplayScreenProps) {
  const replay = useHash();
  const teams = useTeams(props);
  if (replay === null) return <ReplayPanel view={EMPTY_REPLAY_VIEW} controls={INERT_REPLAY_CONTROLS} teams={teams} />;
  if (!ID.test(replay)) return <FailureAlert failure={REPLAY_NOT_FOUND} />;
  return <FollowedReplay key={replay} {...props} replay={replay} />;
}
