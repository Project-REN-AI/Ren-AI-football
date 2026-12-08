// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { readFileSync } from "node:fs";
import { parseArgs } from "node:util";
import { changedLines } from "./changed-lines";
import { type LineCoverage, readCoverage } from "./coverage-report";
import { productionCodeOf } from "./production-code";

const MINIMUM_PERCENT = 90; // See ADR-0013
const USAGE = "usage: diff-coverage [--json] --base <ref> --target <ref> --service <path> <coverage-report>...";

interface UncoveredFile {
  readonly file: string;
  readonly lines: readonly number[];
}

interface DiffCoverage {
  readonly service: string;
  readonly executable: number;
  readonly covered: number;
  readonly percent: number;
  readonly minimumPercent: number;
  readonly passed: boolean;
  readonly uncovered: readonly UncoveredFile[];
  readonly unreported: readonly string[];
}

interface Options {
  readonly base: string;
  readonly target: string;
  readonly service: string;
  readonly json: boolean;
  readonly reports: readonly string[];
}

function parsedArgs(argv: readonly string[]) {
  try {
    return parseArgs({
      args: [...argv],
      options: {
        base: { type: "string" },
        target: { type: "string" },
        service: { type: "string" },
        json: { type: "boolean", default: false },
      },
      allowPositionals: true,
    });
  } catch (error) {
    throw new Error(`${error instanceof Error ? error.message : String(error)}\n${USAGE}`);
  }
}

function parseOptions(argv: readonly string[]): Options {
  const { values, positionals } = parsedArgs(argv);
  const { base, target, json } = values;
  const service = values.service?.replace(/\/+$/, "");
  if (!base || !target || !service || positionals.length === 0) throw new Error(USAGE);
  return { base, target, service, json, reports: positionals };
}

function normalized(reportPath: string): string {
  return reportPath.replaceAll("\\", "/").replace(/^(\.\/)+/, "");
}

function sameFile(file: string, reportPath: string): boolean {
  return reportPath === file || file.endsWith(`/${reportPath}`) || reportPath.endsWith(`/${file}`);
}

function reportLines(coverage: LineCoverage, file: string): ReadonlyMap<number, boolean> | undefined {
  let best: { readonly length: number; readonly lines: ReadonlyMap<number, boolean> } | undefined;
  for (const [reportPath, lines] of coverage) {
    const path = normalized(reportPath);
    if (sameFile(file, path) && (!best || path.length > best.length)) best = { length: path.length, lines };
  }
  return best?.lines;
}

function diffCoverage({ base, target, service, reports }: Options): DiffCoverage {
  const isProductionCode = productionCodeOf(target, service);
  const coverage = readCoverage(reports.map((path) => readFileSync(path, "utf8")));
  let executable = 0;
  let covered = 0;
  const uncovered: UncoveredFile[] = [];
  const unreported: string[] = [];
  for (const [file, lines] of changedLines(base, target)) {
    if (!isProductionCode(file) || lines.length === 0) continue;
    const report = reportLines(coverage, file);
    if (!report) {
      unreported.push(file);
      continue;
    }
    const missed: number[] = [];
    for (const line of lines) {
      const hit = report.get(line);
      if (hit === undefined) continue;
      executable += 1;
      if (hit) covered += 1;
      else missed.push(line);
    }
    if (missed.length > 0) uncovered.push({ file, lines: missed });
  }
  const percent = executable === 0 ? 100 : (covered * 100) / executable;
  return {
    service,
    executable,
    covered,
    percent,
    minimumPercent: MINIMUM_PERCENT,
    passed: percent >= MINIMUM_PERCENT,
    uncovered: uncovered.toSorted((left, right) => left.file.localeCompare(right.file)),
    unreported: unreported.toSorted(),
  };
}

function describe(result: DiffCoverage): string {
  const verdict = result.passed ? "passed" : "failed";
  const shownPercent = (Math.floor(result.percent * 10) / 10).toFixed(1);
  const lines = [
    `diff coverage of ${result.service}: ${shownPercent}% (${result.covered}/${result.executable} changed executable lines), minimum ${result.minimumPercent}%: ${verdict}`,
  ];
  if (!result.passed) {
    lines.push("uncovered changed lines:");
    for (const { file, lines: missed } of result.uncovered) lines.push(`  ${file}: ${missed.join(", ")}`);
  }
  for (const file of result.unreported) lines.push(`not in any coverage report: ${file}`);
  return lines.join("\n");
}

try {
  const options = parseOptions(process.argv.slice(2));
  const result = diffCoverage(options);
  console.log(options.json ? JSON.stringify(result) : describe(result));
  process.exit(result.passed ? 0 : 1);
} catch (error) {
  console.error(error instanceof Error ? error.message : String(error));
  process.exit(1);
}
