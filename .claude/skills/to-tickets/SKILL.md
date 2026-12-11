---
name: to-tickets
description: Break a plan, spec, or the current conversation into a set of tracer-bullet tickets, each declaring its blocking edges, published to the configured tracker (edges as text in one file per ticket locally, or native blocking links on a real tracker).
disable-model-invocation: true
---

# To Tickets

Break a plan, spec, or conversation into a set of **tickets**: tracer-bullet vertical slices, each declaring the tickets that **block** it.

The issue tracker and triage label vocabulary should have been provided to you. If not, tell the user to run `/setup-matt-pocock-skills`.

## Process

### 1. Gather context

Work from whatever is already in the conversation context. If the user passes a reference (a spec path, an issue number or URL) as an argument, fetch it and read its full body and comments.

### 2. Explore the codebase (optional)

If you have not already explored the codebase, do so to understand the current state of the code. Ticket titles and descriptions should use the project's domain glossary vocabulary, and respect ADRs in the area you're touching.

Look for opportunities to prefactor the code to make the implementation easier. "Make the change easy, then make the easy change."

### 3. Draft vertical slices

Break the work into **tracer bullet** tickets.

<vertical-slice-rules>

- Each slice cuts a narrow but COMPLETE path through every layer (schema, API, UI, tests): vertical, NOT a horizontal slice of one layer
- A completed slice is demoable or verifiable on its own
- Each slice is sized to fit in a single fresh context window
- Any prefactoring should be done first

</vertical-slice-rules>

Give each ticket its **blocking edges**: the other tickets that must complete before it can start. A ticket with no blockers can start immediately.

**Wide refactors are the exception to vertical slicing.** A **wide refactor** is one mechanical change (rename a column, retype a shared symbol) whose **blast radius** fans across the whole codebase, so a single edit breaks thousands of call sites at once and no vertical slice can land green. Don't force it into a tracer bullet; sequence it as **expand–contract**. First expand: add the new form beside the old so nothing breaks. Then migrate the call sites over in batches sized by blast radius (per package, per directory), each batch its own ticket blocked by the expand, keeping CI green batch to batch because the old form still exists. Finally contract: delete the old form once no caller remains, in a ticket blocked by every migrate batch. When even the batches can't stay green alone, keep the sequence but let them share an integration branch that all block a final integrate-and-verify ticket; green is promised only there.

### 4. Quiz the user

Present the proposed breakdown as a numbered list. For each ticket, show:

- **Title**: short descriptive name
- **Blocked by**: which other tickets (if any) must complete first
- **What it delivers**: the end-to-end behaviour this ticket makes work

Ask the user:

- Does the granularity feel right? (too coarse / too fine)
- Are the blocking edges correct: does each ticket only depend on tickets that genuinely gate it?
- Should any tickets be merged or split further?

Iterate until the user approves the breakdown.

### 5. Publish the tickets to the configured tracker

Publish the approved tickets. **How** depends on the tracker `/setup-matt-pocock-skills` configured; the tickets are the same either way, only the shape of the blocking edges changes:

- **Local files** → write one file per ticket under `.scratch/<feature-slug>/issues/<NN>-<slug>.md`, numbered from `01` in dependency order (blockers first). Each file's "Blocked by" lists the numbers/titles it depends on. Use the per-ticket file template below: one ticket per file, never a single combined file.
- **A real issue tracker (GitHub, Linear, …)** → publish one issue per ticket in dependency order (blockers first) so each ticket's blocking edges can reference real identifiers. Use the platform's native blocking relationship where it has one; otherwise set each ticket's "Blocked by" to the blocking issues. If the source was an existing issue, make each ticket its sub-issue (tracker doc's operation). Apply the `ready-for-agent` triage label unless instructed otherwise; the tickets are agent-grabbable by construction. When the repo has a `requisitos.md` with `domains:` in its frontmatter, also give every issue its **milestone**: see [Milestone](#milestone) below.

Work the **frontier**: any ticket whose blockers are all done. For a purely linear chain that means top to bottom.

Do NOT close or modify any parent issue.

**Proof:** every criterion names the evidence that proves it. A test that fails without the change is the default. Use a command and the output it must print for a script or a CLI. Use a feature of the `verify-ren-football` feature map, and what its ARIA snapshot must show, for behaviour a fan sees. The reviewer checks this proof before it reads code, so a criterion with no runnable proof is not ready.

**From a spec issue (label `spec`):** every ticket is its sub-issue, and every acceptance criterion cites the spec item ids it delivers (`- [ ] … (US3, D2)`). An item no ticket delivers goes in one comment on the spec whose first line is `<!-- spec-out-of-scope -->`, with the reason. Then run, from the code repo, `bun scripts/ticket-coverage/main.ts <spec>`: the cut is done only when it prints `ok`. While it lists items, add them to a ticket or declare them out of scope, and run it again.

<local-ticket-template>

# <NN>: <Ticket title>

**What to build:** the end-to-end behaviour this ticket makes work, from the user's perspective, not a layer-by-layer implementation list.

**Blocked by:** the numbers/titles of the tickets that gate this one, or "None (can start immediately)".

**Status:** ready-for-agent

- [ ] Acceptance criterion 1
- [ ] Acceptance criterion 2

</local-ticket-template>

<issue-template>

## Parent

A reference to the parent issue on the tracker (if the source was an existing issue, otherwise omit this section).

## What to build

The end-to-end behaviour this ticket makes work, from the user's perspective, not layer-by-layer implementation.

## Acceptance criteria

- [ ] Criterion 1 (US1, D2)
- [ ] Criterion 2 (T3)

## Proof

- Criterion 1: a test that fails without it.
- Criterion 2: `verify-ren-football`, feature `<feature from its feature map>`; the ARIA snapshot shows <what>.

## Blocked by

- A reference to each blocking ticket, or "None (can start immediately)". Omit this section when blockers were set as native edges.

</issue-template>

In either form, avoid specific file paths or code snippets: they go stale fast. Exception: if a prototype produced a snippet that encodes a decision more precisely than prose can (state machine, reducer, schema, type shape), inline it and note briefly that it came from a prototype. Trim to the decision-rich parts, not a working demo, just the important bits.

## Milestone

In a repo whose `requisitos.md` frontmatter has `domains:` (Ren AI Football / Scout, where `requisitos.md` lives in the private `Project-REN-AI/Ren-AI-football-docs` while the issues go to `Project-REN-AI/Ren-AI-football`), every issue is created with a **milestone**: the planned milestone of the domain the ticket implements. The milestone is a projection of `requisitos.md`, never a new decision.

1. **Find the ticket's domain `§n`.** It is the domain of the session that produced the spec (`Domínio de agora: §<n>`), not the domains the body cites.
2. **Read that domain's milestone** from the record whose `id` is `<n>`:

   ```bash
   grep -nE "^\s*- \{ id: <n>," <docs-repo>/requisitos.md
   #   - { id: 6, name: "Partida ao vivo", scope: mvp, milestone: M1 }
   ```

3. **Create the milestone if it is missing**, then create the issue with it. Titles are exactly `M0`, `M1`, `M2`, `M3`.

| Case | Milestone |
| --- | --- |
| Domain with `milestone: M0`…`M3` | that value, literally |
| Domain with `milestone: v2` | none: omit it |
| Ticket overridden in `milestone_overrides:` | the override's milestone |

Keep the `§n` in the title with the spec-order prefix: `NN — §<n> <title>`. The `§n` is the readable domain reference; the milestone is the authoritative one.
