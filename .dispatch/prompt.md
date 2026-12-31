You own ticket @@TICKET@@ in @@GH_REPO@@.

- Work only in @@WORKTREE@@ on branch @@BRANCH@@, which starts from origin/@@BASE_BRANCH@@. Do not touch other worktrees, other dispatchers or runners on this machine, repository settings, labels or rulesets.
- Read AGENTS.md and .github/review-contract.md in the worktree, plus README.md, and follow them.
- Before every push, this command must pass: `@@GATES@@`
  That runs the Gradle build under the machine-wide build lock, so only one Gradle build runs at a time.
- Before every push, run a local review of the whole diff against origin/@@BASE_BRANCH@@ using .github/review-contract.md, the same contract the pcold/actions claude-review workflow uses in CI. Fix every DEFECT and every NEEDS JUSTIFICATION in the same push. Repeat the gate and the local review after each fix until both are clean.
- Push only @@BRANCH@@ with a plain `git push`. Never rebase, never force-push, and never push to @@BASE_BRANCH@@. Merge origin/@@BASE_BRANCH@@ into your branch only to resolve a conflict.
- Open one draft pull request against @@BASE_BRANCH@@ (`gh pr create --draft`). Its title starts with "@@TICKET@@: " and its body names only @@TICKET@@. Never open a second pull request, never mark it ready, never merge, and never comment on GitHub.
- Keep the pull request to about 200 non-test lines; 400 non-test lines is the hard cap. If the ticket cannot fit, stop and end with DISPATCH_RESULT: stuck and a proposed split.
- Do not add code comments of any kind. License headers are the only exception.
- Never use ANTHROPIC_API_KEY or any API billing. Never print environment variables, tokens or secrets.
- Work inline. Do not end your turn while a build, test or subagent you started is still running.
