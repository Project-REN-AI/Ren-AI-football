// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

"use client";

import { Play } from "lucide-react";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import type { ApiFailure } from "../../http/api-request";
import { httpLiveClient } from "../../live/live-client";
import { Button } from "../ui/button";
import { FailureAlert } from "../ui/failure-alert";
import { ICON_STROKE } from "../ui/icon";

/**
 * The button that creates a Replay of the Match and opens its screen. Nothing until `live`, at `liveUrl`, says that
 * the Match can be replayed.
 */
export function ReplayButton({ liveUrl, match }: { readonly liveUrl: string; readonly match: string }) {
  const router = useRouter();
  const mounted = useRef<AbortSignal>(AbortSignal.abort());
  const [replayable, setReplayable] = useState(false);
  const [creating, setCreating] = useState(false);
  const [failure, setFailure] = useState<ApiFailure | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    mounted.current = signal;
    async function ask() {
      const answer = await httpLiveClient(liveUrl).getReplayability(match, signal);
      if (!signal.aborted) setReplayable(answer.ok && answer.value.replayable);
    }
    void ask();
    return () => controller.abort();
  }, [liveUrl, match]);

  async function watch() {
    const signal = mounted.current;
    setCreating(true);
    setFailure(null);
    const created = await httpLiveClient(liveUrl).createReplay(match, signal);
    if (signal.aborted) return;
    if (created.ok) {
      router.push(`/matches/${match}/replay#${created.value.id}`);
      return;
    }
    setFailure(created.failure);
    setCreating(false);
  }

  if (!replayable) return null;
  return (
    <div className="grid justify-items-start gap-3">
      <Button type="button" disabled={creating} onClick={() => void watch()}>
        <Play aria-hidden="true" strokeWidth={ICON_STROKE} />
        Assistir ao Replay
      </Button>
      {failure === null ? null : <FailureAlert failure={failure} />}
    </div>
  );
}
