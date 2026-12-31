## Why

- Neither the compiler nor the tests check what a comment says, so it stays wrong after the code below it changes, and the next reader trusts it.
- ESLint has no built-in rule that rejects every comment, so a project otherwise writes its own rule or repeats the request in each review. An `eslint-disable` comment also turns off a rule in the project's own configuration, but not this check.
- In a project that already has comments, such a rule fails until someone deletes all of them. The baseline records the existing comments, so a project can turn on the check first and delete them later.

## Usage

`conventions.ui-no-comments` fails `check` on comments in the TypeScript under `ui/`. It runs the ESLint (9.24 or later) and `typescript-eslint` installed there, with its own configuration, so make both `uiNoComments` and `uiNoCommentsBaseline` depend on the task that installs them. License headers stay, and so do `eslint-disable` and `eslint-enable` comments with a reason after `--`, and `@ts-expect-error` comments with a reason after `--`, `—`, `:` or `because`. An `eslint-disable` comment does not silence the check. `uiNoCommentsBaseline` records the number of existing comments per file in `ui-no-comments-baseline.json`. After you delete recorded comments, run it again, because `check` also fails when the file lists comments or files that are gone. The `uiNoComments` extension has these settings:

| Setting | Default |
| --- | --- |
| `directory` | `ui` |
| `nodeExecutable` | `"node"`, from the `PATH` |
| `generated` | `**/generated/**`, `dist/**` and `coverage/**`; files under `directory` that are not checked. `add` keeps the defaults |
