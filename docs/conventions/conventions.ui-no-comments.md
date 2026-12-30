`conventions.ui-no-comments` fails `check` on comments in the TypeScript under `ui/`. It runs the ESLint (9.24 or later) and `typescript-eslint` installed there, with its own configuration, so make both `uiNoComments` and `uiNoCommentsBaseline` depend on the task that installs them. License headers stay, and so do `eslint-disable` and `eslint-enable` comments with a reason after `--`, and `@ts-expect-error` comments with a reason after `--`, `—`, `:` or `because`. An `eslint-disable` comment does not silence the check. `uiNoCommentsBaseline` records the number of existing comments per file in `ui-no-comments-baseline.json`. After you delete recorded comments, run it again, because `check` also fails when the file lists comments or files that are gone. The `uiNoComments` extension has these settings:

| Setting | Default |
| --- | --- |
| `directory` | `ui` |
| `nodeExecutable` | `"node"`, from the `PATH` |
| `generated` | `**/generated/**`, `dist/**` and `coverage/**`; files under `directory` that are not checked. `add` keeps the defaults |
