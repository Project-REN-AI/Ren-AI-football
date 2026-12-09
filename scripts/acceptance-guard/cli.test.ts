// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { runAcceptanceGuard } from "./cli";

const FEATURE = "services/go-example/acceptance/greeting.feature";
const STEPS = "services/go-example/acceptance/greeting_steps_test.go";
const ACCEPTANCE_TITLE = "test(acceptance): cover the greeting by name";
const IMPLEMENTATION_TITLE = "feat(go-example): greet by name";

const GREETING = `Feature: Greeting

  Scenario: Greeting a visitor
    When a visitor asks for a greeting
    Then the service answers "Hello, visitor"
`;

const PENDING_GREETING = `${GREETING}
  @pending @issue-42
  Scenario: Greeting by name
    When "Ada" asks for a greeting
    Then the service answers "Hello, Ada"
`;

let repo: string;

function git(...args: string[]): string {
  const result = spawnSync("git", args, { cwd: repo, encoding: "utf8" });
  if (result.status !== 0) throw new Error(`git ${args.join(" ")}: ${result.stderr}`);
  return result.stdout.trim();
}

function write(path: string, content: string): void {
  const absolute = join(repo, path);
  mkdirSync(dirname(absolute), { recursive: true });
  writeFileSync(absolute, content);
}

function commit(message: string): string {
  git("add", "--all");
  git("commit", "--quiet", "--allow-empty", "-m", message);
  return git("rev-parse", "HEAD");
}

function guard(base: string, target: string, title: string) {
  return runAcceptanceGuard(["--base", base, "--target", target, "--title", title], { cwd: repo });
}

beforeEach(() => {
  repo = mkdtempSync(join(tmpdir(), "acceptance-guard-"));
  git("init", "--quiet", "--initial-branch=develop");
  git("config", "user.email", "fixture@example.com");
  git("config", "user.name", "fixture");
  git("config", "commit.gpgsign", "false");
  write("services/go-example/service.json", JSON.stringify({ language: "go", dependsOn: [] }));
  write("services/go-example/internal/greeting/greeting.go", "package greeting\n");
  write(FEATURE, GREETING);
  write(STEPS, "package acceptance\n");
});

afterEach(() => {
  rmSync(repo, { recursive: true, force: true });
});

describe("acceptance guard CLI", () => {
  describe("on a test(acceptance) PR", () => {
    it("passes a pending scenario that cites its ticket, with its steps, only under acceptance/", () => {
      const base = commit("base");
      write(FEATURE, PENDING_GREETING);
      write(STEPS, "package acceptance\n\nfunc greetingByName() {}\n");
      const target = commit("add pending scenario");

      const { exitCode, output } = guard(base, target, ACCEPTANCE_TITLE);

      expect(exitCode).toBe(0);
      expect(output).toBe("acceptance-guard: ok");
    });

    it("fails every file outside acceptance/, telling to split the implementation into its own PR", () => {
      const base = commit("base");
      write(FEATURE, PENDING_GREETING);
      write("services/go-example/internal/greeting/greeting.go", "package greeting\n\nfunc Greet() {}\n");
      write("README.md", "# Ren Football\n");
      const target = commit("add pending scenario and its implementation");

      const { exitCode, output } = guard(base, target, ACCEPTANCE_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain("README.md: outside acceptance/");
      expect(output).toContain("services/go-example/internal/greeting/greeting.go: outside acceptance/");
      expect(output).not.toContain(FEATURE);
      expect(output).toContain("own PR");
    });

    it.each([
      ["@issue-42", "missing @pending"],
      ["@pending", "missing @issue-<n>"],
      ["@pending @issue-", "missing @issue-<n>"],
    ])("fails a new scenario tagged only %j with %j, at the scenario line", (tags, message) => {
      const base = commit("base");
      write(FEATURE, PENDING_GREETING.replace("@pending @issue-42", tags));
      const target = commit("add scenario");

      const { exitCode, output } = guard(base, target, ACCEPTANCE_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain(`${FEATURE}:8: new scenario "Greeting by name" ${message}`);
    });

    it("fails a new Scenario Outline without tags and passes one inheriting them from its Rule", () => {
      const base = commit("base");
      write(
        FEATURE,
        `${GREETING}
  Scenario Outline: Greeting in a language
    When "<name>" asks for a greeting in <language>
    Then the service answers "<greeting>"

    Examples:
      | name | language | greeting   |
      | Ada  | Spanish  | Hola, Ada  |

  @pending @issue-43
  Rule: Greetings are polite

    Scenario: Greeting at night
      When a visitor asks for a greeting at night
      Then the service answers "Good evening, visitor"
`,
      );
      const target = commit("add outline and rule");

      const { exitCode, output } = guard(base, target, ACCEPTANCE_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain(`${FEATURE}:7: new scenario "Greeting in a language" missing @pending`);
      expect(output).not.toContain("Greeting at night");
      expect(output).not.toContain("Greeting a visitor");
    });

    it("fails a new scenario named like an existing one", () => {
      const base = commit("base");
      write(FEATURE, GREETING + GREETING.slice(GREETING.indexOf("\n  Scenario")));
      const target = commit("add a scenario with a known name");

      const { exitCode, output } = guard(base, target, ACCEPTANCE_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain(`${FEATURE}:7: new scenario "Greeting a visitor" missing @pending and @issue-<n>`);
    });

    it("fails an untagged scenario after a description line that only looks like a doc string", () => {
      const base = commit("base");
      write(
        FEATURE,
        GREETING.replace("Feature: Greeting\n", 'Feature: Greeting\n  """\n') +
          "\n  Scenario: Sneaky untagged\n    When a visitor asks for a greeting\n",
      );
      const target = commit("hide a scenario");

      const { exitCode, output } = guard(base, target, ACCEPTANCE_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain(`new scenario "Sneaky untagged" missing @pending and @issue-<n>`);
    });

    it("fails an untagged scenario after a Feature description line that only looks like a step", () => {
      const base = commit("base");
      write(
        FEATURE,
        GREETING.replace(
          "Feature: Greeting\n",
          'Feature: Greeting\n  Given this feature describes greetings\n  """\n',
        ) +
          '\n  Scenario: Sneaky untagged\n    When a visitor asks for a greeting\n      """\n      hello\n      """\n',
      );
      const target = commit("hide a scenario");

      const { exitCode, output } = guard(base, target, ACCEPTANCE_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain(`new scenario "Sneaky untagged" missing @pending and @issue-<n>`);
    });

    it.each([
      [
        "in another language",
        "# language: pt\nFuncionalidade: Saudação\n\n  Cenário: Saudar visitante\n",
        "Gherkin in English",
      ],
      ["without a Feature", "Funcionalidade: Saudação\n\n  Cenário: Saudar visitante\n", "no Feature"],
      [
        "with an open doc string",
        'Feature: Farewell\n\n  Scenario: Leaving\n    When a visitor leaves\n      """\n',
        "open doc string",
      ],
    ])("fails a feature %s, which it cannot judge", (_, content, message) => {
      const base = commit("base");
      write("services/go-example/acceptance/other.feature", content);
      const target = commit("add feature");

      const { exitCode, output } = guard(base, target, ACCEPTANCE_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain(`services/go-example/acceptance/other.feature: ${message}`);
    });

    it("judges a feature whose path is not valid UTF-8", () => {
      const base = commit("base");
      const directory = join(repo, "services/go-example/acceptance");
      writeFileSync(
        Buffer.concat([Buffer.from(`${directory}/a`), Buffer.from([0xff]), Buffer.from(".feature")]),
        GREETING,
      );
      const target = commit("add feature with an odd name");

      const { exitCode, output } = guard(base, target, ACCEPTANCE_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain(`new scenario "Greeting a visitor" missing @pending and @issue-<n>`);
    });

    it("passes a new feature whose tags every scenario inherits", () => {
      const base = commit("base");
      write(
        "services/go-example/acceptance/farewell.feature",
        `@pending @issue-44
Feature: Farewell

  Scenario: Saying goodbye
    When a visitor leaves
    Then the service answers "Goodbye, visitor"
`,
      );
      const target = commit("add feature");

      expect(guard(base, target, ACCEPTANCE_TITLE).exitCode).toBe(0);
    });
  });

  describe("on any other PR", () => {
    it.each([
      ["drops the whole tag line", "  @pending\n", ""],
      ["drops only the token", "  @pending @issue-42\n", "  @issue-42\n"],
      ["drops the token between others", "  @slow @pending @issue-42\n", "  @slow @issue-42\n"],
    ])("passes removing @pending when it %s, together with the implementation", (_, before, after) => {
      write(FEATURE, PENDING_GREETING.replace("  @pending @issue-42\n", before));
      const base = commit("pending scenario");
      write(FEATURE, PENDING_GREETING.replace("  @pending @issue-42\n", after));
      write("services/go-example/internal/greeting/greeting.go", "package greeting\n\nfunc Greet() {}\n");
      const target = commit("implement greeting by name");

      const { exitCode, output } = guard(base, target, IMPLEMENTATION_TITLE);

      expect(exitCode).toBe(0);
      expect(output).toBe("acceptance-guard: ok");
    });

    it("fails a changed step, telling to open an issue against the acceptance test", () => {
      write(FEATURE, PENDING_GREETING);
      const base = commit("pending scenario");
      write(STEPS, "package acceptance\n\nfunc greetingByName() {}\n");
      const target = commit("write the step");

      const { exitCode, output } = guard(base, target, IMPLEMENTATION_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain(`${STEPS}:2: only removing @pending is allowed under acceptance/`);
      expect(output).toContain("open an issue against the acceptance test");
    });

    it("fails a changed scenario step, even next to a removed @pending", () => {
      write(FEATURE, PENDING_GREETING);
      const base = commit("pending scenario");
      write(
        FEATURE,
        PENDING_GREETING.replace("  @pending @issue-42\n", "  @issue-42\n").replace("Hello, Ada", "Hi, Ada"),
      );
      const target = commit("loosen the scenario");

      const { exitCode, output } = guard(base, target, IMPLEMENTATION_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain(`${FEATURE}:10: only removing @pending is allowed under acceptance/`);
      expect(output).not.toContain(`${FEATURE}:7:`);
    });

    it.each([
      ["re-indents it", "@issue-42\n"],
      ["adds a comment", "  @issue-42 # later\n"],
    ])("fails removing @pending when the tag line also %s", (_, after) => {
      write(FEATURE, PENDING_GREETING);
      const base = commit("pending scenario");
      write(FEATURE, PENDING_GREETING.replace("  @pending @issue-42\n", after));
      const target = commit("touch the tag line");

      const { exitCode, output } = guard(base, target, IMPLEMENTATION_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain(`${FEATURE}:7: only removing @pending is allowed under acceptance/`);
    });

    it("fails removing an @pending line inside a doc string, which is a step argument", () => {
      const withDocString = PENDING_GREETING.replace(
        '    When "Ada" asks for a greeting\n',
        '    When "Ada" asks for a greeting with the note\n      """\n      @pending\n      """\n',
      );
      write(FEATURE, withDocString);
      const base = commit("pending scenario");
      write(FEATURE, withDocString.replace('      """\n      @pending\n', '      """\n'));
      const target = commit("change the step argument");

      const { exitCode, output } = guard(base, target, IMPLEMENTATION_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain(`${FEATURE}:11: only removing @pending is allowed under acceptance/`);
    });

    it("fails removing an @pending line from a real doc string after a description line that looks like one", () => {
      const withDocString = PENDING_GREETING.replace("Feature: Greeting\n", 'Feature: Greeting\n  """\n').replace(
        '    When "Ada" asks for a greeting\n',
        '    When "Ada" asks for a greeting with the note\n      """\n      @pending\n      """\n',
      );
      write(FEATURE, withDocString);
      const base = commit("pending scenario");
      write(FEATURE, withDocString.replace('      """\n      @pending\n', '      """\n'));
      const target = commit("change the step argument");

      const { exitCode } = guard(base, target, IMPLEMENTATION_TITLE);

      expect(exitCode).toBe(1);
    });

    it("fails removing an @pending line from the doc string of a step with empty text", () => {
      const withDocString = PENDING_GREETING.replace(
        '    When "Ada" asks for a greeting\n',
        '    When "Ada" asks for a greeting\n    And \n      """\n      @pending\n      """\n',
      );
      write(FEATURE, withDocString);
      const base = commit("pending scenario");
      write(FEATURE, withDocString.replace('      """\n      @pending\n', '      """\n'));
      const target = commit("change the step argument");

      expect(guard(base, target, IMPLEMENTATION_TITLE).exitCode).toBe(1);
    });

    it("passes removing @pending from a feature with a language comment after its header", () => {
      const commented = PENDING_GREETING.replace(
        "Feature: Greeting\n",
        "Feature: Greeting\n  # language: pt-BR terms follow GLOSSARY.md\n",
      );
      write(FEATURE, commented);
      const base = commit("pending scenario");
      write(FEATURE, commented.replace("  @pending @issue-42\n", "  @issue-42\n"));
      const target = commit("implement greeting by name");

      expect(guard(base, target, IMPLEMENTATION_TITLE).exitCode).toBe(0);
    });

    it("names why it cannot judge a protected feature", () => {
      write(FEATURE, `# language: pt\n${PENDING_GREETING}`);
      const base = commit("pending scenario");
      write(FEATURE, `# language: pt\n${PENDING_GREETING.replace("  @pending @issue-42\n", "  @issue-42\n")}`);
      const target = commit("implement greeting by name");

      const { exitCode, output } = guard(base, target, IMPLEMENTATION_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain(`${FEATURE}: Gherkin in English only, found language pt`);
    });

    it("fails a new scenario", () => {
      const base = commit("base");
      write(FEATURE, PENDING_GREETING);
      const target = commit("add scenario");

      const { exitCode, output } = guard(base, target, IMPLEMENTATION_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain(`${FEATURE}:6: only removing @pending is allowed under acceptance/`);
    });

    it("fails dropping a tag line that carries more than @pending", () => {
      write(FEATURE, PENDING_GREETING);
      const base = commit("pending scenario");
      write(FEATURE, PENDING_GREETING.replace("  @pending @issue-42\n", ""));
      const target = commit("drop the tags");

      const { exitCode, output } = guard(base, target, IMPLEMENTATION_TITLE);

      expect(exitCode).toBe(1);
      expect(output).toContain(`${FEATURE}:7: only removing @pending is allowed under acceptance/`);
    });

    it.each([
      ["added", (): void => write("services/go-example/acceptance/farewell.feature", "Feature: Farewell\n")],
      ["deleted", (): void => rmSync(join(repo, STEPS))],
    ])("fails a file %s under acceptance/", (_, change) => {
      const base = commit("base");
      change();
      const target = commit("change acceptance/");

      const { exitCode } = guard(base, target, IMPLEMENTATION_TITLE);

      expect(exitCode).toBe(1);
    });

    it("judges only the changes since the merge base, ignoring what landed on the base branch meanwhile", () => {
      const fork = commit("base");
      write(FEATURE, PENDING_GREETING);
      const base = commit("acceptance PR landed on develop");
      git("switch", "--quiet", "--create", "feature", fork);
      write("services/go-example/internal/greeting/greeting.go", "package greeting\n\nfunc Greet() {}\n");
      const target = commit("implementation");

      expect(guard(base, target, IMPLEMENTATION_TITLE).exitCode).toBe(0);
    });
  });

  it("exits 1 with usage when the title is missing", () => {
    const target = commit("base");

    const { exitCode, output } = runAcceptanceGuard(["--base", target, "--target", target], { cwd: repo });

    expect(exitCode).toBe(1);
    expect(output).toContain("usage: acceptance-guard");
  });

  it("exits 1 when a ref does not exist", () => {
    const base = commit("base");

    const { exitCode, output } = guard(base, "nope", IMPLEMENTATION_TITLE);

    expect(exitCode).toBe(1);
    expect(output).toContain("acceptance-guard: git merge-base");
  });
});
