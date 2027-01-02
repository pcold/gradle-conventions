## Why

- Without a limit in the build, an author learns that a change is too large to review after opening the pull request, when splitting it means redoing finished work.
- A size script in CI has to leave out tests, follow renames and find the merge base. If it compares with the tip of the base branch instead, it also counts the changes of other people.
- Git does not install hooks from a clone, so each contributor has to set `core.hooksPath` by hand. Those who forget find a failed `check` in CI instead of before the push. Here `check` runs `installGitHooks`, which installs the hook unless the clone has its own hooks.

## Usage

Apply `dev.pmcb.conventions.diff-size` to add `diffSize` and `installGitHooks` to `check`. `diffSize` counts the added and deleted non-test lines since the merge base with `baseRef`, and fails above `cap`. `installGitHooks` writes a `pre-push` hook that runs `check`, and leaves existing hooks alone. The `diffSize` extension has these settings:

| Setting | Default |
| --- | --- |
| `baseRef` | `"origin/main"` |
| `cap` | `400` |
| `planSize` | `250`; a larger change logs a warning |
| `testGlobs` | `src/test`, `src/*Test` and `src/testFixtures`; paths that do not count |
| `exceptionFile`, `exceptionEnvironment` | not set; a file that exists, or the name of an environment variable that is not blank, lets a change exceed `cap` |
| `hooksDirectory` | `".githooks"` |
