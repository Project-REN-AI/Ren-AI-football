// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

const KEYWORD_LINE =
  /^(?<keyword>Feature|Business Need|Ability|Rule|Background|Scenario Outline|Scenario Template|Scenario|Example|Examples|Scenarios):\s*(?<name>.*)$/;
const STEP_LINE = /^(?:Given|When|Then|And|But|\*) /;
const LANGUAGE_HEADER = /^\s*#\s*language\s*:\s*(?<language>[a-zA-Z\-_]+)\s*$/;
const DOC_STRING_DELIMITER = /^("""|```)/;
const ENGLISH = "en";

export interface Scenario {
  readonly name: string;
  readonly line: number;
  readonly tags: ReadonlySet<string>;
}

export interface Feature {
  readonly scenarios: readonly Scenario[];
  readonly tagLines: ReadonlySet<number>;
}

/** Why a .feature file cannot be judged: it is not English Gherkin this parser reads the way the runners do. */
export class UnreadableFeature extends Error {}

function tagsOf(line: string): string[] | undefined {
  if (!line.startsWith("@")) return undefined;
  const tokens = line.split(/\s+/);
  const comment = tokens.findIndex((token) => token.startsWith("#"));
  return comment === -1 ? tokens : tokens.slice(0, comment);
}

/**
 * Every Scenario, Scenario Outline and their English synonyms in a .feature file, with the 1-based line of the keyword
 * and the tags it carries, including those inherited from its Feature and Rule; and the 1-based lines that are tag lines,
 * outside doc strings. Throws UnreadableFeature for a file in another language, without a Feature or with an open doc
 * string.
 */
export function parseFeature(feature: string): Feature {
  const scenarios: Scenario[] = [];
  const tagLines = new Set<number>();
  let hasFeature = false;
  let featureTags: readonly string[] = [];
  let ruleTags: readonly string[] = [];
  let pendingTags: string[] = [];
  let inHeader = true;
  let inSteps = false;
  let afterStep = false;
  let docStringDelimiter: string | undefined;
  for (const [index, text] of feature.split("\n").entries()) {
    const line = text.trim();
    if (docStringDelimiter !== undefined) {
      if (line.startsWith(docStringDelimiter)) docStringDelimiter = undefined;
      continue;
    }
    if (line === "") continue;
    if (line.startsWith("#")) {
      const language = inHeader ? LANGUAGE_HEADER.exec(text)?.groups?.["language"] : undefined;
      if (language !== undefined && language !== ENGLISH) {
        throw new UnreadableFeature(`Gherkin in English only, found language ${language}`);
      }
      continue;
    }
    inHeader = false;
    const delimiter = afterStep ? DOC_STRING_DELIMITER.exec(line)?.[1] : undefined;
    afterStep = false;
    if (delimiter !== undefined) {
      docStringDelimiter = delimiter;
      continue;
    }
    const tags = tagsOf(line);
    if (tags !== undefined) {
      tagLines.add(index + 1);
      pendingTags.push(...tags);
      continue;
    }
    const { keyword, name = "" } = KEYWORD_LINE.exec(line)?.groups ?? {};
    switch (keyword) {
      case "Feature":
      case "Business Need":
      case "Ability":
        hasFeature = true;
        inSteps = false;
        featureTags = pendingTags;
        ruleTags = [];
        break;
      case "Rule":
        inSteps = false;
        ruleTags = pendingTags;
        break;
      case "Background":
        inSteps = true;
        break;
      case "Examples":
      case "Scenarios":
        inSteps = false;
        break;
      case "Scenario":
      case "Scenario Outline":
      case "Scenario Template":
      case "Example":
        inSteps = true;
        scenarios.push({ name, line: index + 1, tags: new Set([...featureTags, ...ruleTags, ...pendingTags]) });
        break;
      case undefined:
        afterStep = inSteps && STEP_LINE.test(text.trimStart());
        break;
      default:
        break;
    }
    pendingTags = [];
  }
  if (docStringDelimiter !== undefined) throw new UnreadableFeature("open doc string");
  if (!hasFeature) throw new UnreadableFeature("no Feature");
  return { scenarios, tagLines };
}
