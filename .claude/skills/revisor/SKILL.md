---
name: revisor
description: "Independent pre-PR review of one Ren Football ticket by fresh subagents that did not write the code. A reviewer reruns the author's proof and maps each acceptance criterion to it. Two hunters look for problems no CI check covers and must prove each one by running it. A fresh validator per finding tries to refute it. A verdict agent posts one verdict on the issue for the reviewed sha and turns code findings into checagem issues. The PR script refuses to open a PR without a clean verdict for the branch head. Takes the issue number and the branch."
---

Review is the top of the pyramid: the expensive layer, for what types, lint, tests and the CI checks cannot decide. This skill checks the proof first and hunts only where no check reaches. Every code finding it confirms becomes a candidate for a new check, so the next review has less to look for.

The session that wrote the code runs this skill but never judges. Every judgement below comes from a fresh subagent that has not seen the work. Your part is to spawn them, give each one exactly the inputs named here, and relay their reports verbatim.

Every subagent is `Agent` with `subagent_type: "general-purpose"`, `model: "opus"`, and the `effort` its step names. Effort is `low` or `medium`, never higher. Each subagent checks out the pushed branch in its own worktree (`isolation: "worktree"`). It never edits, commits or pushes the branch. Every GitHub call is `gh api` REST, with `R=repos/Project-REN-AI/Ren-AI-football`.

## 0. Inputs

Fix these inputs, the same for every subagent:

- `n`: the issue number.
- `branch`: the branch name.
- `S`: the pushed head.
- `round`: 1, or one more than the last `revisor` comment on the issue.
- The author's last `<!-- prova sha=S -->` comment on the issue. If none exists for `S`, stop: the author posts it first (`implement`, step 5).

## 1. Proof and criteria (one reviewer, `effort: "medium"`)

> You review ticket #`n` on branch `branch` at sha `S`. You did not write it.
>
> **Read:**
> - the ticket, with its `## Proof` section: `gh api $R/issues/<n>` and its comments;
> - the spec: `gh api $R/issues/<n>/parent` and the parent's comments. A comment marked `<!-- spec-part -->` or `<!-- spec-amend -->` is part of the spec;
> - the diff: `git diff origin/develop...S`;
> - `CLAUDE.md`.
>
> Never read the docs repository.
>
> **Proof first.** For each acceptance criterion, in order, rerun at `S` the command the author's `prova` comment gives for it. Mark the criterion:
> - **provado:** the output shows the criterion holds, and the proof is the kind `## Proof` asks for. A test counts only if it fails without the criterion; when in doubt, break the code in your worktree and watch it fail.
> - **devolvido:** say what is missing or what the rerun printed.
>
> The spec items a criterion cites are part of it. A `D` is proved by the check it names.
>
> **Weak spots.** If every criterion is provado, list up to five weak spots. A weak spot is where a wrong result would most likely slip past both the proof and the CI checks. The CI checks are: the type checkers, the linters, `check-comments`, `repo-invariants`, `workflow-policy`, `acceptance-guard`, `diff-coverage`, `problem-registry` and `knip`. Skip anything one of them already enforces. Give each weak spot one line, with its file.
>
> Edit nothing. Report the table of criteria and the weak spots.

If any criterion is devolvido, skip steps 2 and 3. The verdict is `devolve` and costs one reviewer.

## 2. Hunt (two hunters, in parallel)

Skip the hunt when the diff touches no production code (docs, tests or config only). Otherwise each hunter gets `branch`, `S`, the ticket text, the weak spots verbatim, its focus, and this brief:

> Find problems in your focus only, in lines this diff changed, that no CI check catches. Prove each one with a run against the real code at `S`: a failing test, a repro script, or command output that shows the wrong behavior. Keep repros in your own worktree. Report each finding with:
> - its `file:line`;
> - a one-line claim;
> - the exact command and its output;
> - the output the ticket or rule requires;
> - the class of mistake, in a short phrase that would fit another ticket.
>
> Leave out what you did not run, style, nits, and risks that need a future change. No findings is a valid result.

The two focuses:

- **Behaviour (`effort: "medium"`).**
  - A wrong result, a real edge case, a null, a swallowed error, a transaction.
  - A caller or contract that breaks. Look at every call site.
  - Concurrency, only with a concrete interleaving.
  - Authn and authz, a leaked secret, injection.
  - LLM output used unvalidated or executed (C04).
- **Spec and rules (`effort: "low"`).**
  - The diff does what the ticket does not ask, or misses what it asks.
  - A test asserts the opposite of the spec.
  - A rule of `CLAUDE.md` that no CI check enforces is broken, quoted word for word.

## 3. Validate (one fresh validator per finding, `effort: "low"`)

Merge duplicate findings. For each finding, spawn a new validator with only the claim, the `file:line` and the command, never the hunter's reasoning:

> Try to refute this claim at sha `S`. Rerun the command, read every caller involved, and check whether the output really breaks what the ticket or the quoted rule requires. Answer **confirmado**, with the output that shows the failure, or **refutado**, with the evidence. Edit nothing.

Keep only the **confirmado** findings. Never keep:

- a line the diff did not touch;
- what a CI check already catches;
- a theoretical DoS or race without a concrete interleaving;
- a rule silenced with `#<issue>` or `ADR-NNNN` on its line.

Never drop an authz failure or an internal detail leaked in a `500` Problem.

## 4. Verdict (one fresh agent, `effort: "low"`)

It gets `n`, `S`, `round`, the criteria table, the confirmed findings with their validator outputs, and the counts raised and refuted. It gives every devolvido criterion and every confirmed finding an id, `R<round>-<k>`, and an **origin**, the earliest place it could have been caught:

- `ticket`: the ticket asked for it and the code does not deliver it.
- `spec`: the spec was ambiguous, wrong or silent.
- `codigo`: the ticket and spec were right; the code is wrong.

**Finding becomes a check.** For each confirmed `codigo` finding, it names the cheapest check that would have caught the class before review: a type, a lint rule, an architecture test, a rule in `repo-invariants`, or `nenhum` when only judgement can. The check goes into a job CI already runs, never a new job. For each class with a check:

- Search the open issues labelled `checagem`: `gh api "$R/issues?state=open&labels=checagem&per_page=100"`.
- **The class is already there:** comment one occurrence line on that issue: `#<n> R<round>-<k>: <file:line>`.
- **It is new:** create an issue titled `checagem: <class>` with label `checagem`. Its body, in Portuguese, gives the class, this occurrence, and the check proposed.

The sloth reports every `checagem` issue with two or more occurrences, so a recurring correction turns into a check.

It posts exactly one comment with `gh api $R/issues/<n>/comments -F body=@<file>`:

```
<!-- revisor veredito=<limpo|devolve> sha=<S> -->
Rodada <R>: <k> critério(s) provado(s), <k> devolvido(s); achados: <k> levantado(s), <k> refutado(s), <k> confirmado(s).

- R1-1 origem=codigo checagem=#<issue>|nenhum <file:line> <claim>: <command> → <output>; exigido: <expected>
...

| Critério | Prova |
|---|---|
| <criterion> | <command or file:test> or devolvido |

---
_Generated by [Claude Code](https://claude.ai/code)_
```

The verdict is `limpo` only when every criterion is provado and no finding is confirmed. The `open-pr` script reads the first line. The sha must be the branch head the PR opens from.

## 5. Next rounds

The author fixes each id, or rejects it with evidence. Then the author pushes, posts a new `prova` for the new head, and comments `<!-- autor-ia sha=<new head> -->` with one line per id. Run this skill again with the new `S`:

- **Step 1:** the reviewer also gets the earlier verdict and the `autor-ia` comment. It marks each earlier id as resolved, dismissed with a justification the code does not contradict, or open. It looks for weak spots only in `git diff <old S>..<new S>`.
- **Step 2:** only a hunter whose focus that diff touches runs, and only on that diff.
- **Step 3:** each finding the author rejected gets a new validator, with the author's evidence added.

A merge of `develop` that changes the head also needs a round, with the same scope.

A criterion the author decides not to deliver never closes by a paragraph. It stays open until the developer's decision is recorded on the issue and a new ticket for it exists, linked in the comment.
