// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

export type SpecItemId = `${"US" | "D" | "T"}${number}`;

export const AMENDMENT_MARKER = "<!-- spec-amend -->";
export const CONTINUATION_MARKER = "<!-- spec-part -->";
export const OUT_OF_SCOPE_MARKER = "<!-- spec-out-of-scope -->";

const DEFINITION = /^\*\*((?:US|D|T)[1-9]\d*)\.\*\*/gm;
const CITATION = /\b((?:US|D|T)[1-9]\d*)\b/g;

export interface SpecText {
  readonly body: string;
  readonly comments: readonly string[];
}

export interface SpecItems {
  readonly ids: readonly SpecItemId[];
  readonly duplicates: readonly SpecItemId[];
  readonly outOfScope: ReadonlySet<SpecItemId>;
}

function startsWith(marker: string): (comment: string) => boolean {
  return (comment) => comment.trimStart().startsWith(marker);
}

/** Returns the comments that are part of the spec: continuations of the body and amendments, in order. */
export function specSections(spec: SpecText): string[] {
  const isPart = (comment: string) => startsWith(CONTINUATION_MARKER)(comment) || startsWith(AMENDMENT_MARKER)(comment);
  return [spec.body, ...spec.comments.filter(isPart)];
}

/** Reads the item ids a spec defines (a line starting with `**US1.**`, `**D1.**` or `**T1.**`) and those declared out of scope. */
export function specItems(spec: SpecText): SpecItems {
  const ids: SpecItemId[] = [];
  const duplicates: SpecItemId[] = [];
  for (const section of specSections(spec)) {
    for (const match of section.matchAll(DEFINITION)) {
      const id = match[1] as SpecItemId;
      if (ids.includes(id)) duplicates.push(id);
      else ids.push(id);
    }
  }
  const outOfScope = new Set(spec.comments.filter(startsWith(OUT_OF_SCOPE_MARKER)).flatMap(citedItems));
  return { ids, duplicates, outOfScope };
}

/** Returns every item id a text cites, such as a ticket's acceptance criteria. */
export function citedItems(text: string): SpecItemId[] {
  return [...text.matchAll(CITATION)].map((match) => match[1] as SpecItemId);
}

/** Returns the spec items no ticket cites and that were not declared out of scope, in spec order. */
export function uncoveredItems(spec: SpecItems, ticketBodies: readonly string[]): SpecItemId[] {
  const cited = new Set(ticketBodies.flatMap(citedItems));
  return spec.ids.filter((id) => !cited.has(id) && !spec.outOfScope.has(id));
}
