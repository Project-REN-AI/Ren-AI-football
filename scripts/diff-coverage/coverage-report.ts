// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

/** Executable lines of each file a coverage report names, true when some test executed the line. */
export type LineCoverage = ReadonlyMap<string, ReadonlyMap<number, boolean>>;

type MutableCoverage = Map<string, Map<number, boolean>>;

const GO_BLOCK = /^(.+):(\d+)\.\d+,(\d+)\.\d+ (\d+) (\d+)$/;
const JACOCO_TAG = /<(\/?)(package|sourcefile|line)\b([^>]*)>/g;

function record(coverage: MutableCoverage, file: string, line: number, covered: boolean): void {
  const lines = coverage.get(file) ?? new Map<number, boolean>();
  lines.set(line, covered || (lines.get(line) ?? false));
  coverage.set(file, lines);
}

function readLcov(text: string, coverage: MutableCoverage): void {
  let file: string | undefined;
  for (const raw of text.split("\n")) {
    const line = raw.trim();
    if (line.startsWith("SF:")) file = line.slice("SF:".length);
    else if (line === "end_of_record") file = undefined;
    else if (line.startsWith("DA:") && file !== undefined) {
      const [number = "", count = ""] = line.slice("DA:".length).split(",");
      record(coverage, file, Number(number), Number(count) > 0);
    }
  }
}

function attribute(attributes: string, name: string): string {
  const match = new RegExp(`\\b${name}="([^"]*)"`).exec(attributes);
  if (!match) throw new Error(`JaCoCo report: <${attributes.trim()}> has no ${name} attribute`);
  return match[1] ?? "";
}

function readJacoco(text: string, coverage: MutableCoverage): void {
  let packageName = "";
  let file: string | undefined;
  for (const [, closing, tag, attributes = ""] of text.matchAll(JACOCO_TAG)) {
    if (closing) {
      if (tag === "sourcefile") file = undefined;
      continue;
    }
    if (tag === "package") packageName = attribute(attributes, "name");
    else if (tag === "sourcefile") {
      const name = attribute(attributes, "name");
      file = packageName === "" ? name : `${packageName}/${name}`;
    } else if (file !== undefined) {
      const missed = Number(attribute(attributes, "mi"));
      const covered = Number(attribute(attributes, "ci"));
      if (missed + covered > 0) record(coverage, file, Number(attribute(attributes, "nr")), covered > 0);
    }
  }
}

function readCoverprofile(text: string, coverage: MutableCoverage): void {
  for (const raw of text.split("\n")) {
    const line = raw.trim();
    if (line === "" || line.startsWith("mode:")) continue;
    const block = GO_BLOCK.exec(line);
    if (!block) throw new Error(`Go coverprofile: malformed block ${JSON.stringify(line)}`);
    const [, file = "", start, end, statements, count] = block;
    if (Number(statements) === 0) continue;
    for (let number = Number(start); number <= Number(end); number += 1) {
      record(coverage, file, number, Number(count) > 0);
    }
  }
}

/**
 * Reads LCOV, JaCoCo XML and Go coverprofile reports, recognized by content, into one LineCoverage keyed by the path
 * each report names; a line executed in any report is covered.
 */
export function readCoverage(texts: readonly string[]): LineCoverage {
  const coverage: MutableCoverage = new Map();
  for (const text of texts) {
    if (text.trimStart().startsWith("mode:")) readCoverprofile(text, coverage);
    else if (/<report\b/.test(text)) readJacoco(text, coverage);
    else readLcov(text, coverage);
  }
  return coverage;
}
