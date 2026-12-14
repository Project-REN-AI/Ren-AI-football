---
name: fila
description: "Take a finished, committed ticket of the Ren AI Football (Scout) repo through develop's merge queue until it merges: merge develop, open the PR with Closes #n, turn on auto-merge and watch it to MERGED. Every /implement ends here. Takes the issue number."
---

The fila is `develop`'s merge queue. Every `/implement` ends here: the PR goes up as soon as the work is done, the queue tests it on top of `develop` and merges it.

**Entering the fila is the developer's OK for the whole way to `MERGED`.** Updating the branch, resolving a conflict, fixing a failed check and re-enabling auto-merge after the queue drops the PR need no new OK. Stop and ask (AskUserQuestion, so it reaches the phone) only on a product doubt, after three attempts that did not fix the same failure, or when the PR was closed.

Load the `scout-config` skill for how to open PRs and turn on auto-merge in a remote session, where `gh pr` fails with 403.

The argument is the issue number the PR will `Closes`. Without it, read it from the branch name or the commits, or ask. Never guess.

## 1. Check your side

`git status -sb`: on the ticket branch, the tree clean, the work committed, the local gate of `/implement` green on this HEAD. Anything else: stop and report.

## 2. Merge develop

```bash
git fetch origin develop
git merge origin/develop
```

Merge `develop` in, never rebase onto it: conflicts are resolved once, in a merge, and step 3 then folds the result. On conflict, call the Skill tool with `resolving-merge-conflicts`, then rerun the local gate only for the modules whose files the resolution edited. A clean merge needs no rerun: the queue tests the merge result.

## 3. Fold into one commit

The queue merges by **rebase**, which keeps each commit's author; a squash would record the PR author instead. So the branch enters the queue as a single commit on top of `origin/develop`, authored and committed by the developer's personal identity:

```bash
git reset --soft origin/develop
GIT_COMMITTER_NAME="Gabriel Machado" GIT_COMMITTER_EMAIL="gmomenezes@gmail.com" \
  git commit --author="Gabriel Machado <gmomenezes@gmail.com>" \
  -m '<type>(<scope>): <subject> (#<n>)' -m 'Co-Authored-By: <the session attribution line>'
git rev-list --count origin/develop..HEAD   # must print 1
git log -1 --format='%an <%ae> | %cn <%ce>' # only the personal identity
```

The subject is exactly the PR title of step 4. Run it after step 2, so the merge of `develop` folds in too.

## 4. Ship

1. `git push --force-with-lease -u origin HEAD` (in a remote session: `git -c push.negotiate=true push --force-with-lease -u origin HEAD`). The branch is yours; folding rewrites it.
2. The fold changed the head: run the `revisor` again for the new head (its next round reviews only `git diff <old>..<new>`).
3. Write the PR body with the `pr` skill's template, in Portuguese. It ends with `Closes #<n>`.
4. Open the PR **into `develop`** with the script, the only way a ticket PR opens: `bun scripts/open-pr/main.ts --ticket <n> --title '<type>(<scope>): <subject> (#<n>)' --body-file <file> --head <branch>`. It refuses a title outside that form, a body without `Closes #<n>`, and a branch head without a clean `revisor` verdict.
5. Turn on auto-merge with the **rebase** method, never squash: `gh api -X PUT repos/Project-REN-AI/Ren-AI-football/pulls/<pr>/ccr/auto_merge -f merge_method=rebase`. With the merge queue on, this is what puts the PR in the queue.

## 5. Watch to MERGED

- **Remote session:** subscribe to the PR's activity (`subscribe_pr_activity`) and end the turn; CI results, reviews and the merge arrive as events.
- **Local session:** poll `gh pr view <pr> --json state,mergeStateStatus,statusCheckRollup` in the background every 60 s.

React on your own:

| Event | Reaction |
|---|---|
| A required check failed | Read its log, fix on the branch, rerun the local gate for what changed, fold again (step 3), push. Auto-merge stays on |
| The queue dropped the PR | Find why (failed check in the merge group, conflict). Fix, push, and turn auto-merge on again |
| Conflict with `develop` | Back to step 2, fold again (step 3), then step 4 |
| `MERGED` | Unsubscribe or stop polling, and report the PR and the commit on `develop` with its author |
| PR closed without merge | Stop and ask |

Three attempts that did not fix the same failure: stop and ask, with what you tried.
