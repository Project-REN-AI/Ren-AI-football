---
name: verify-ren-football
description: Launch and drive the Ren Football web app (Next.js in web/, reading the catalog API) the way a fan does, and capture proof (ARIA snapshots, screenshots, logs). Use when you must show a web/catalog change working in the real app, not just in unit tests, with or without Docker.
---

# Verify Ren Football

Code repo: `/home/user/Ren-AI-football` (override with `REPO`). The primary user surface is `web/` (Next.js 16, pt-BR UI). It reads the **catalog** API (`services/catalog`, Spring Boot) at `CATALOG_API_URL` (default `http://127.0.0.1:8084`). Other surfaces (example services in Go/Python/Java, catalog REST, Grafana) are listed in `features/README.md`.

Never add agent config to the code repo; never commit there. Leave its `git status` unchanged (`web/.next` is git-ignored build output).

## Two launch modes

### A. Docker-free (proven): web + catalog stub

Mirrors CI's e2e job (`.github/workflows/ci.yml`, step "e2e (Playwright on the production image, catalog stubbed by WireMock)"), replacing WireMock with `scripts/catalog-stub.mjs`, which serves the same mappings from `web/e2e/catalog-stub/mappings/catalog.json` (method + exact `urlPath`; anything else answers plain `404`).

```sh
S=.claude/skills/verify-ren-football/scripts
export RUN_DIR=<scratch dir for pids/logs>   # default $TMPDIR/verify-ren-football
$S/control.sh up        # catalog stub on :8090, live stub on :8095, `next build` once if web/.next missing, `next start` on :3100
$S/control.sh doctor    # exit 0 = worth driving
```

- Ready: `up` prints `ready: http://127.0.0.1:3100 ...` only after `/__admin/health` on the catalog stub, the replayability of the replayable Match on the live stub and `/competitions` on the web all answer.
- `MODE=dev` uses `next dev` instead (slower first render; hot reload). Delete `web/.next` to force a fresh production build after code changes (`up` reuses an existing build).
- The live stub (`web/e2e/live-stub/main.ts <port> <web origin>`) plays a synthetic Match by itself, one event per second while someone watches. The web gets its address in `LIVE_API_URL`. It answers only a browser at `$WEB_URL`, so open the web there and not at `localhost`.
- Ports: `WEB_PORT` (3100), `STUB_PORT` (8090), `LIVE_PORT` (8095). Avoid 3000/8084/8085, which the Compose stack uses. `up` refuses if a port is busy: do not drive an instance you did not start. Two runs side by side need distinct ports and `RUN_DIR`s.
- Requires `bun` and `node`; `web/node_modules` must exist (`bun install` at repo root).

### B. Full stack with Docker (documented, not proven here)

From README "Ambiente local" and `docs/compose.md`, profile `catalog` = otel-lgtm + postgres (tmpfs, init SQL creates role/db `catalog`) + redis + catalog + web:

```sh
cd $REPO
docker compose --profile catalog up -d --build
docker compose --profile catalog ps          # wait until all are healthy (web waits for catalog /readyz)
curl -s "http://localhost:8084/competitions?offset=0&limit=50"
# web at http://127.0.0.1:3000, Grafana at http://localhost:3001
REN_FOOTBALL_WEB_URL=http://127.0.0.1:3000 bun run --cwd web test:e2e   # only valid with stub data, see gotchas
docker compose --profile catalog down
```

- Flyway migrations run on catalog startup; the DB starts empty each time (tmpfs). Data comes only from the Sincronização against football-data.org, which needs `FOOTBALL_DATA_API_KEY` in the shell; without it each Competition ends `FAILED` / `missing-credentials` and the web shows no competitions. The repo's e2e asserts stub fixtures, so against real data use the journeys in `features/` with whatever data exists.
- CI-equivalent with Docker: `docker run` the WireMock image from `docker compose --profile test-images config --images` with the mappings mounted at `/home/wiremock/mappings`, and the web image with `CATALOG_API_URL=http://catalog-stub:8080`.
- Examples: `docker compose --profile examples up -d --build`, then `curl "http://localhost:808{1,2,3}/greetings?name=Ana"`.

## Doctor

`$S/control.sh doctor`: our pids alive, stub serves `Premier League`, live stub says its Match can be replayed, web renders `/competitions` with `Premier League`, prints `.next/BUILD_ID`. If anything fails, `down` then `up`; read `$RUN_DIR/web.log`, `stub.log`, `live.log`, `build.log`.

## Drive

- Repo e2e (the canonical journey): `$S/control.sh e2e` (sets `REN_FOOTBALL_WEB_URL`, runs `playwright test` in `web/`). Extra args pass through. The Replay test starts its own live server on `LIVE_PORT`, so the command stops the live stub and starts it again at the end.
- Scripted journey with evidence: `node $S/journey.mjs http://127.0.0.1:3100 <evidence-dir>`. Resolves `playwright` from `$REPO/web/node_modules`. Writes `NN-<step>.aria.txt` (URL + ARIA snapshot) and `NN-<step>.png` per step.
- Ad hoc: write a Playwright script the same way (`createRequire($REPO/web/package.json)` then `require("playwright")`). Use roles/names from `features/*.md`; the UI is Portuguese ("Competições", "Partidas", "Times", "Temporadas", nav "Principal", breadcrumb nav "Trilha").
- HTTP edge: `curl -i http://127.0.0.1:3100/api/<anything>` returns `application/problem+json` 404 `common.not-found`.

## Evidence

Put proofs in a dir outside both repos (e.g. the session scratchpad `verify-evidence/`). Standards:
- Drive the real user path (nav links, table links), not direct URLs, except when the feature is a deep link.
- Capture each action's resulting state (ARIA + screenshot), not just the final screen.
- Side effects: the stub log (`$RUN_DIR/stub.log`) shows which catalog calls each page made; copy it into the evidence dir. The web writes nothing to the catalog; the only thing it creates is a Replay, in `live`.
- The stub is a mock at the real HTTP boundary (same as CI); say so in reports. A claim about catalog behavior itself (sync, persistence, quotas) needs mode B.
- Copy `$RUN_DIR/*.log` into the evidence dir before `down` if you need them in the proof.

## Cleanup

`$S/control.sh down` kills only the pids recorded in `$RUN_DIR` (and their children), leaving logs and evidence. Never `pkill next`/`pkill node`. Mode B: `docker compose --profile <p> down`. Optionally `rm -rf $REPO/web/.next` (ignored by git).

## Helpers

- `scripts/control.sh up|doctor|e2e [args]|down`
- `scripts/catalog-stub.mjs <mappings-dir> <port>`
- `scripts/journey.mjs <web-url> <evidence-dir>`

Feature recipes: `features/README.md`.
