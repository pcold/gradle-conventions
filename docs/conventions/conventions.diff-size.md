Apply `conventions.diff-size` to add `diffSize` and `installGitHooks` to `check`. `diffSize` counts the added and deleted non-test lines since the merge base with `baseRef`, and fails above `cap`. `installGitHooks` writes a `pre-push` hook that runs `check`, and leaves existing hooks alone. The `diffSize` extension has these settings:

| Setting | Default |
| --- | --- |
| `baseRef` | `"origin/main"` |
| `cap` | `400` |
| `planSize` | `250`; a larger change logs a warning |
| `testGlobs` | `src/test`, `src/*Test` and `src/testFixtures`; paths that do not count |
| `exceptionFile`, `exceptionEnvironment` | not set; a file that exists, or the name of an environment variable that is not blank, lets a change exceed `cap` |
| `hooksDirectory` | `".githooks"` |
