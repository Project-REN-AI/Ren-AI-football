// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";

export type ChangedLines = ReadonlyMap<string, readonly number[]>;

const NEW_FILE = /^\+\+\+ (.+?)\t?$/;
const HUNK = /^@@ -\d+(?:,\d+)? \+(\d+)(?:,(\d+))? @@/;

function unifiedDiff(base: string, target: string): string {
  const result = spawnSync(
    "git",
    [
      "-c",
      "core.quotePath=false",
      "diff",
      "--unified=0",
      "--no-color",
      "--no-ext-diff",
      "--no-prefix",
      "--find-renames",
      `${base}...${target}`,
      "--",
    ],
    { encoding: "utf8", maxBuffer: 256 * 1024 * 1024 },
  );
  if (result.status !== 0) throw new Error(`git diff ${base}...${target} failed: ${result.stderr.trim()}`);
  return result.stdout;
}

function unquoted(name: string): string {
  return name.startsWith('"') ? (JSON.parse(name) as string) : name;
}

/** The lines each file has added or changed in target since its merge base with base, keyed by repo-relative target path. */
export function changedLines(base: string, target: string): ChangedLines {
  const changed = new Map<string, number[]>();
  let current: number[] | undefined;
  let inHeader = false;
  for (const line of unifiedDiff(base, target).split("\n")) {
    if (line.startsWith("diff --git ")) {
      inHeader = true;
      current = undefined;
      continue;
    }
    if (inHeader) {
      const file = NEW_FILE.exec(line);
      if (!file) continue;
      inHeader = false;
      const [, name = ""] = file;
      if (name === "/dev/null") continue;
      current = [];
      changed.set(unquoted(name), current);
      continue;
    }
    const hunk = HUNK.exec(line);
    if (!hunk || !current) continue;
    const start = Number(hunk[1]);
    const count = hunk[2] === undefined ? 1 : Number(hunk[2]);
    for (let offset = 0; offset < count; offset += 1) current.push(start + offset);
  }
  return changed;
}
