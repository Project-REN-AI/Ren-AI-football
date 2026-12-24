// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";

export const REPOSITORY = fileURLToPath(new URL("../..", import.meta.url));

/** The `docker` arguments that name the stack of the chain, for a Compose command to follow. Run them from `REPOSITORY`. */
export const COMPOSE: readonly string[] = [
  "compose",
  "--file",
  "compose.yaml",
  "--file",
  "web/e2e-chain/compose.overlay.yaml",
  "--project-name",
  "ren-football-chain",
  "--profile",
  "live",
];

const REQUEST = `
import sys, urllib.error, urllib.request
method, url = sys.argv[1:]
try:
    answer = urllib.request.urlopen(urllib.request.Request(url, method=method), timeout=30)
except urllib.error.HTTPError as error:
    answer = error
print(answer.status)
print(answer.read().decode())
`;

export interface Answer {
  readonly status: number;
  readonly body: unknown;
}

/** What `url` answers from inside the network of the stack, the only place the management ports are reached from. */
export function askInside(method: "GET" | "POST", url: string): Answer {
  const output = execFileSync(
    "docker",
    [...COMPOSE, "exec", "--no-TTY", "ingestion", "python", "-c", REQUEST, method, url],
    { cwd: REPOSITORY, encoding: "utf8" },
  );
  const [status = "", ...body] = output.split("\n");
  return { status: Number(status), body: JSON.parse(body.join("\n")) };
}
