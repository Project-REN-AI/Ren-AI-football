// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

const KEYWORD_LINE =
  /^(?<keyword>Feature|Rule|Background|Scenario Outline|Scenario Template|Scenario|Example|Examples|Scenarios):\s*(?<name>.*)$/;
const DOC_STRING_DELIMITER = /^("""|```)/;

export interface Scenario {
  readonly name: string;
  readonly line: number;
  readonly tags: ReadonlySet<string>;
}

export interface Feature {
  readonly scenarios: readonly Scenario[];
  readonly tagLines: ReadonlySet<number>;
}

function tagsOf(line: string): string[] | undefined {
  const trimmed = line.trim();
  if (!trimmed.startsWith("@")) return undefined;
  const tokens = trimmed.split(/\s+/);
  const comment = tokens.findIndex((token) => token.startsWith("#"));
  return comment === -1 ? tokens : tokens.slice(0, comment);
}

/**
 * Every Scenario, Scenario Outline and their synonyms in a .feature file, with the 1-based line of the keyword and the
 * tags it carries, including those inherited from its Feature and Rule; and the 1-based lines that are tag lines, outside
 * doc strings.
 */
export function parseFeature(feature: string): Feature {
  const scenarios: Scenario[] = [];
  const tagLines = new Set<number>();
  let featureTags: readonly string[] = [];
  let ruleTags: readonly string[] = [];
  let pendingTags: string[] = [];
  let docStringDelimiter: string | undefined;
  for (const [index, text] of feature.split("\n").entries()) {
    const line = text.trim();
    const delimiter = DOC_STRING_DELIMITER.exec(line)?.[1];
    if (docStringDelimiter !== undefined) {
      if (delimiter === docStringDelimiter) docStringDelimiter = undefined;
      continue;
    }
    if (delimiter !== undefined) {
      docStringDelimiter = delimiter;
      continue;
    }
    if (line === "" || line.startsWith("#")) continue;
    const tags = tagsOf(line);
    if (tags !== undefined) {
      tagLines.add(index + 1);
      pendingTags.push(...tags);
      continue;
    }
    const { keyword, name = "" } = KEYWORD_LINE.exec(line)?.groups ?? {};
    switch (keyword) {
      case "Feature":
        featureTags = pendingTags;
        ruleTags = [];
        break;
      case "Rule":
        ruleTags = pendingTags;
        break;
      case "Scenario":
      case "Scenario Outline":
      case "Scenario Template":
      case "Example":
        scenarios.push({ name, line: index + 1, tags: new Set([...featureTags, ...ruleTags, ...pendingTags]) });
        break;
      case undefined:
      default:
        break;
    }
    pendingTags = [];
  }
  return { scenarios, tagLines };
}
