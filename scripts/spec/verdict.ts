// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

export type Outcome = "limpo" | "devolve";
export type FindingOrigin = "ticket" | "spec" | "codigo";

export interface Verdict {
  readonly outcome: Outcome;
  readonly sha: string;
  readonly findings: readonly { readonly id: string; readonly origin: FindingOrigin }[];
}

const HEADER = /^<!-- revisor veredito=(limpo|devolve) sha=([0-9a-f]{40}) -->/;
const FINDING = /^- (R\d+-\d+) origem=(ticket|spec|codigo)\b/gm;

/** Builds the first line of a reviewer verdict comment. */
export function verdictMarker(outcome: Outcome, sha: string): string {
  return `<!-- revisor veredito=${outcome} sha=${sha} -->`;
}

/** Reads a reviewer verdict from a comment body, or undefined when the comment is not one. */
export function parseVerdict(comment: string): Verdict | undefined {
  const header = HEADER.exec(comment.trimStart());
  if (header === null) return undefined;
  const findings = [...comment.matchAll(FINDING)].map((match) => ({
    id: match[1] ?? "",
    origin: match[2] as FindingOrigin,
  }));
  return { outcome: header[1] as Outcome, sha: header[2] ?? "", findings };
}

/** Returns the last verdict among a ticket's comments, in comment order. */
export function latestVerdict(comments: readonly string[]): Verdict | undefined {
  return comments.map(parseVerdict).findLast((verdict) => verdict !== undefined);
}
