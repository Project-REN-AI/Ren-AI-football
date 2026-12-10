---
name: revisor
description: "Independent pre-PR review of one Ren Football ticket by fresh subagents that did not write the code: a reviewer maps each acceptance criterion to its proving test, focused hunters look for problems that each must be proved by a command they ran, a fresh validator per finding tries to refute it, and a verdict agent posts one verdict on the issue for the reviewed sha. The PR script refuses to open a PR without a clean verdict for the branch head. Takes the issue number and the branch."
---

The session that wrote the code runs this skill, but it never judges. Every judgement below comes from a fresh subagent that has not seen the work. Your part is to spawn them, give each one exactly the inputs named here, and relay their reports verbatim.

Every subagent is `Agent` with `subagent_type: "general-purpose"`, `model: "opus"`, and the `effort` its step names. Effort is `low` or `medium`, never higher. Each subagent checks out the pushed branch in its own worktree (`isolation: "worktree"`) and never edits, commits or pushes the branch. Every GitHub call is `gh api` REST, with `R=repos/Project-REN-AI/Ren-AI-football`.

## 0. Inputs

Push first. Then fix the inputs, the same for every subagent:

- `n`: the issue number.
- `branch`: the branch name.
- `S`: the pushed head, `git rev-parse HEAD` after `git push`.
- `round`: 1, or one more than the last `revisor` comment on the issue.

## 1. Criteria (one reviewer, `effort: "medium"`)

> You review ticket #`n` on branch `branch` at sha `S`. You did not write it.
>
> Read the ticket and its spec: `gh api $R/issues/<n>`, its comments, `gh api $R/issues/<n>/parent` and the parent's comments. A comment marked `<!-- spec-part -->` or `<!-- spec-amend -->` is part of the spec. Read the diff with `git diff origin/develop...S`, and read `CLAUDE.md`. Never read the docs repository.
>
> For each `- [ ]` acceptance criterion, in order, mark it **provado** or **devolvido**. The spec items it cites are part of it; a `D` is proved by the check it names.
> - **provado:** name the test (`file:test name`) that fails without the criterion being met, and run it on `S`. A test that passes whatever the code does does not count.
> - **devolvido:** say what is missing.
>
> Then list up to five **weak spots**, one line each with its file. A weak spot is where a wrong result would most likely slip past those tests: an input class no test covers, a caller the diff changed, a boundary.
>
> Edit nothing.

## 2. Hunt (focused hunters, in parallel)

Plan which hunters apply. A diff that touches only docs skips C and D. Say which ones run and why.

Each hunter gets `branch`, `S`, the ticket text, the weak spots verbatim, its own focus, and this brief:

> Find problems in your focus only, in lines this diff changed. Prove each one with a run against the real code at `S`: a failing test, a repro script, or command output that shows the wrong behavior. Keep repros in your own worktree. Report each finding with `file:line`, a one-line claim, the exact command, its output, and the output the ticket or rule requires. Leave out what you did not run, what CI already catches (format, lint, typecheck, `check-comments`), style, nits, and risks that need a future change. No findings is a valid result.

The four focuses:

- **A, written rules (`effort: "low"`).** A break of a rule in `CLAUDE.md` that applies to that path, quoted word for word. Examples: language, comments, the SPDX header, `domain` free of framework, database, HTTP and messaging, Fake-only tests, test categories.
- **C, correctness (`effort: "medium"`).** Logic that gives a wrong result, a real edge case, a null, a swallowed error, a transaction.
- **D, integration and security (`effort: "medium"`).**
  - A caller or contract that breaks: look at every call site.
  - Concurrency, only with a concrete interleaving.
  - Authn and authz, a leaked secret, injection.
  - LLM output used unvalidated or executed (C04).
  - A broken Problem contract or trace correlation.
- **E, spec and tests (`effort: "medium"`).** The diff does what the ticket does not ask, or misses what it asks. A test asserts the opposite of the spec, or a criterion has a test that would pass without the code. Quote the sentence of the ticket or spec.

## 3. Validate (one fresh validator per finding, `effort: "low"`)

Merge duplicate findings first. Then, for each finding, spawn a new validator. It gets only the claim, the `file:line` and the command, never the hunter's reasoning. Give it this brief:

> Try to refute this claim at sha `S`. Rerun the command, read every caller involved, and check whether the output really breaks what the ticket or the quoted rule requires. Answer **confirmado**, with the output that shows the failure, or **refutado**, with the evidence. Edit nothing.

Keep only the **confirmado** findings. Always drop:

- a line the diff did not touch;
- what CI already catches;
- theoretical DoS or rate limits, and a race without a concrete interleaving;
- a rule silenced in the code with `#<issue>` or `ADR-NNNN` on the same line.

Never drop an authz failure or an internal detail leaked in a `500` Problem: those are defects here.

## 4. Verdict (one fresh agent, `effort: "low"`)

It gets:

- `n`, `S` and `round`;
- the criteria table from step 1;
- the confirmed findings with their validator outputs;
- the count of findings that were raised and the count that were refuted.

It gives every devolvido criterion and every confirmed finding an id, `R<round>-<k>`, and an **origin**: the earliest place the problem could have been caught.

- `ticket`: the ticket asked for it and the code does not deliver it.
- `spec`: the spec was ambiguous, wrong or silent, and the ticket inherited that.
- `codigo`: the ticket and the spec were right, and the code is wrong.

It posts exactly one comment with `gh api $R/issues/<n>/comments -F body=@<file>`:

```
<!-- revisor veredito=<limpo|devolve> sha=<S> -->
Rodada <R>: <k> critério(s) provado(s), <k> devolvido(s); caçadores <A,C,D,E que rodaram>: <k> levantado(s), <k> refutado(s), <k> confirmado(s).

- R1-1 origem=codigo [C] <file:line> <claim>: <command> → <output>; exigido: <expected>
...

| Critério | Prova |
|---|---|
| <criterion> | <file:test> or devolvido |

---
_Generated by [Claude Code](https://claude.ai/code)_
```

The verdict is `limpo` only when every criterion is provado and no finding is confirmed. The `open-pr` script reads the first line: the sha must be the branch head the PR opens from.

## 5. Next rounds

The author fixes each id, or rejects it with evidence. Then the author pushes and comments `<!-- autor-ia sha=<new head> -->` on the issue, one line per id. Run this skill again with the new `S`:

- **Step 1:** the reviewer also gets the earlier verdict and the `autor-ia` comment. It marks each earlier id as resolved, dismissed with a justification the code does not contradict, or open. It looks for weak spots only in `git diff <old S>..<new S>`.
- **Step 2:** runs only the hunters whose focus that diff touches, and only on that diff.
- **Step 3:** each finding the author rejected gets a new validator, with the author's evidence added to its inputs.

A merge of `develop` that changes the head also needs a round, with the same scope.

A criterion the author decides not to deliver never closes by a paragraph. It stays open until the developer's decision is recorded on the issue and a new ticket for it exists, linked in the comment.
