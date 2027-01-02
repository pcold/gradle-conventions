# Rules for changes

- This repository is public. Keep code, docs, and commits generic. Do not name a product or a company.
- Do not add code comments of any kind. License headers are the only exception.
- Keep a pull request to about 200 non-test lines. 400 non-test lines is the hard cap.
- Open one pull request per ticket.
- Never rebase or force-push.
- Merge `main` only to resolve a conflict.
- Before you push, run `./gradlew check`.
- Anything that matters is a build check, not README text.
- A new convention adds `src/main/plugins/<id>.properties`, `docs/conventions/<id>.md`, which opens with a `## Why` section of only 2-4 bullets, each one line that starts with `- ` and contains a letter, and an entry class in `src/test/kotlin/dev/pmcb/conventions/matrix`, and never edits a shared list. `./gradlew updateConventionIndex` writes the README index. `check` fails when one of them is missing, when the doc does not open with that section, or when the index is stale.
- Nested test builds run offline from a shared warm-up, which resolves `requiredPlugins` and `dependencyScripts` of every matrix entry. If a convention or its tests need another dependency, add a build script that resolves it to `dependencyScripts` in the entry. A local warm-up starts from the files of earlier runs, so a local pass does not prove that every script is declared. CI starts without them and fails when a script is missing.
