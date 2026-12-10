---
name: implement
description: "Implement one ticket of the Ren AI Football (Scout) repo end to end: claim it, build it test-first, review it, and hand it to the fila to merge into develop. Takes the issue number."
disable-model-invocation: true
---

Load the `scout-config` skill first: it says how to read and write issues and PRs, locally and in a remote session.

The argument is the **issue number** of the ticket. Fetch the issue, read its full body and comments, and state its title before starting. If the reference is missing or ambiguous, ask.

## 1. Claim

Before touching any file, from the code repo root: `bun scripts/claim/main.ts <n> <your login>`. This is the session's first write. It assigns the ticket and prints it with its whole spec issue and the amendments; that output is the spec you implement.

It refuses, and you stop and report, when the issue is a spec, closed, already assigned, has an open blocker, or is not a sub-issue of a spec. A ticket from before spec issues (its spec is a `.scratch/<slug>/spec.md` path) has no parent: claim it by hand (`gh api --method POST $R/issues/<n>/assignees -f 'assignees[]=<login>'`) and read that file from the docs repository.

## 2. Branch

Branch off the latest `develop`, never off `main`:

```bash
git fetch origin develop
git switch -c <type>/<n>-<short-slug> origin/develop
```

`<type>` is the Conventional Commits type of the work (`feat`, `fix`, `docs`, `chore`, `refactor`, `test`).

## 3. Read the ground rules

Read `CLAUDE.md` and the spec the claim printed. Do not attach the docs repository: the code is the source of truth. Code names of domain concepts come from the existing types and names in the code, and from the spec; never invent them in the file being written.

## 4. Build with poteto-mode

Run `/pstack:poteto-mode` (pstack plugin; in Claude Code read its `SKILL.md` and follow it) with:

- **Goal:** ticket `#<n>` and its spec, as the claim printed them.
- **Done predicate:** every acceptance criterion has a test that fails without the change and passes with it, and the local gate below is green.
- **Proof asked for:** for each criterion, the test that proves it; for user-visible behaviour, evidence from the `verify-ren-football` skill.

When poteto-mode runs `/no-comments`, pass this to Comment Sicko with the scope: a `See ADR-NNNN` pointer is an allowed comment (CLAUDE.md, exception 4) and stays, unless the rule it points to is already enforced by a lint rule, test, schema or script; then it goes, in the same diff.

poteto-mode's own **Opening a PR** step is replaced here: never open the PR from poteto-mode. When it reaches that step, stop it and continue with the local gate, the review and the fila below. "Never block on the human" holds while implementing; it does not cover the grilling or deleting docs.

## 5. Local gate

Before review, run once, from the repo root, the checks of the modules the diff touched:

- **TypeScript (Bun workspaces `scripts`, `web`):** inside the member, `bun fmt --check .`, `bun run typecheck`, `bun run lint`, `bun run test:unit` (or the member's own test scripts)
- **Services:** the gate each service's own manifest declares, in its language (Java, Python, Go)

Every check green is the only pass; fix and rerun what failed.

## 6. Review

This session wrote the code, so it does not judge it. Push the branch (`git -c push.negotiate=true push -u origin HEAD`) and run the `revisor` skill with `#<n>` and the branch. It spawns fresh subagents that have not seen the work: a reviewer maps each criterion to its proving test, focused hunters (rules, correctness, integration and security, spec and tests) prove findings by running them, a fresh validator per finding tries to refute it, and a verdict agent posts one verdict on the issue for your head.

- **`devolve`:** fix every id (the class of the bug, every occurrence) or answer it with evidence. Push, comment `<!-- autor-ia sha=<new head> -->` on the issue with one line per id, and run `revisor` again for the new head. Repeat until `limpo`.
- **A criterion you decide not to deliver:** stop and ask the developer (AskUserQuestion). Only their recorded decision, with a new ticket for the criterion, closes it. Never a paragraph in the PR.
- **`limpo`** for the current head: go on.

## 7. Commit

Commits are English, Conventional Commits, scoped by module: `feat(match-service): derive the scoreboard from match events`. A single-commit branch is fine; the PR is squashed.

## 8. Enter the fila

Report what was done, then call the Skill tool with `fila`, args `<n>`. Do not ask first: running `/implement` is the developer's OK for the whole way to `MERGED`. Do not open the PR outside the fila: only `scripts/open-pr` opens it, and it refuses without a clean verdict for the branch head.

Never close the issue by hand. The PR body's `Closes #<n>` closes it on merge.
