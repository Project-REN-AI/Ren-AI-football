#!/usr/bin/env bash
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="${REPO:-$(git -C "$(dirname "$0")" rev-parse --show-toplevel)}"
RUN_DIR="${RUN_DIR:-${TMPDIR:-/tmp}/verify-ren-football}"
WEB_PORT="${WEB_PORT:-3100}"; STUB_PORT="${STUB_PORT:-8090}"; LIVE_PORT="${LIVE_PORT:-8095}"; MODE="${MODE:-prod}"
WEB_URL="http://127.0.0.1:$WEB_PORT"; STUB_URL="http://127.0.0.1:$STUB_PORT"; LIVE_URL="http://127.0.0.1:$LIVE_PORT"
REPLAYABLE_MATCH=9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d
mkdir -p "$RUN_DIR"
port_free() { ! (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }
wait_for() { for _ in $(seq 1 120); do curl -fsS -o /dev/null --max-time 2 "$1" && return 0; sleep 1; done; echo "timeout waiting for $1" >&2; return 1; }
start_live() {
  nohup bun "$REPO/web/e2e/live-stub/main.ts" "$LIVE_PORT" "$WEB_URL" >>"$RUN_DIR/live.log" 2>&1 &
  echo $! >"$RUN_DIR/live.pid"
}
stop() { f="$RUN_DIR/$1.pid"; [ -f "$f" ] || return 0; pid=$(cat "$f"); pkill -TERM -P "$pid" 2>/dev/null || true; kill "$pid" 2>/dev/null || true; rm -f "$f"; }
case "${1:-}" in
  up)
    port_free "$WEB_PORT" || { echo "port $WEB_PORT busy: not ours, refusing" >&2; exit 1; }
    port_free "$STUB_PORT" || { echo "port $STUB_PORT busy: not ours, refusing" >&2; exit 1; }
    port_free "$LIVE_PORT" || { echo "port $LIVE_PORT busy: not ours, refusing" >&2; exit 1; }
    : >"$RUN_DIR/live.log"; start_live
    nohup node "$HERE/catalog-stub.mjs" "$REPO/web/e2e/catalog-stub/mappings" "$STUB_PORT" >"$RUN_DIR/stub.log" 2>&1 &
    echo $! >"$RUN_DIR/stub.pid"
    cd "$REPO/web"
    if [ "$MODE" = prod ]; then
      [ -f .next/BUILD_ID ] || bun run build >"$RUN_DIR/build.log" 2>&1
      CATALOG_API_URL="$STUB_URL" LIVE_API_URL="$LIVE_URL" nohup bunx next start -H 127.0.0.1 -p "$WEB_PORT" >"$RUN_DIR/web.log" 2>&1 &
    else
      CATALOG_API_URL="$STUB_URL" LIVE_API_URL="$LIVE_URL" nohup bunx next dev -H 127.0.0.1 -p "$WEB_PORT" >"$RUN_DIR/web.log" 2>&1 &
    fi
    echo $! >"$RUN_DIR/web.pid"
    wait_for "$STUB_URL/__admin/health" && wait_for "$LIVE_URL/matches/$REPLAYABLE_MATCH/replayability" && wait_for "$WEB_URL/competitions" && echo "ready: $WEB_URL (catalog stub $STUB_URL, live stub $LIVE_URL)" ;;
  doctor)
    ok=0
    for p in stub live web; do f="$RUN_DIR/$p.pid"; if [ -f "$f" ] && kill -0 "$(cat "$f")" 2>/dev/null; then echo "$p pid $(cat "$f") alive"; else echo "$p NOT running (ours)"; ok=1; fi; done
    curl -fsS "$STUB_URL/competitions" | grep -q "Premier League" && echo "stub serves fixture competitions" || { echo "stub fixture missing"; ok=1; }
    curl -fsS "$LIVE_URL/matches/$REPLAYABLE_MATCH/replayability" | grep -q '"replayable":true' && echo "live stub serves the replayable Match" || { echo "live stub missing"; ok=1; }
    curl -fsS "$WEB_URL/competitions" | grep -q "Premier League" && echo "web renders catalog data from stub" || { echo "web not rendering catalog"; ok=1; }
    [ -f "$REPO/web/.next/BUILD_ID" ] && echo "build id $(cat "$REPO/web/.next/BUILD_ID")"
    exit $ok ;;
  e2e)
    stop live; status=0
    for _ in $(seq 1 20); do port_free "$LIVE_PORT" && break; sleep 0.5; done
    (cd "$REPO/web" && REN_FOOTBALL_WEB_URL="$WEB_URL" REN_FOOTBALL_LIVE_PORT="$LIVE_PORT" bunx playwright test "${@:2}") || status=$?
    start_live; exit "$status" ;;
  down)
    for p in web live stub; do stop "$p"; done
    echo "stopped; logs kept in $RUN_DIR" ;;
  *) echo "usage: $0 up|doctor|e2e [playwright args]|down" >&2; exit 2 ;;
esac
