## Why

- The compiler and the tests do not check comments, so a comment stays wrong after the code below it changes, and the next reader trusts it.
- A rule against comments that is only written down has to be repeated in each review. Here `check` fails on them.
- Deleting the comments of an existing project by hand is slow and loses its `TODO` and `FIXME` notes. `noCommentsFix` writes those to a report before it deletes them.

## Usage

`dev.pmcb.conventions.no-comments` fails `check` on comments in the Kotlin code under `src/`. `noCommentsFix` deletes them and removes them from `no-comments-baseline.xml`. License headers stay, and so do `ktlint-disable` and `detekt:disable` comments with a reason after `--`, `—` or `because`. A one-line reason that starts with `--`, `—`, `:` or `because` stays directly after or below a `@Suppress` that is alone on its line. `@Suppress("NoComments")` and `@Suppress("all")` silence neither task. Before it deletes anything, `noCommentsFix` writes each `TODO`, `FIXME`, `HACK` and workaround comment to a new `build/reports/no-comments/todos-<n>.md`. Run `./gradlew noCommentsFix --preview` to list the comments and write `todos-preview.md` without changing the code.
