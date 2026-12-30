# Rules for changes

- This repository is public. Keep code, docs, and commits generic. Do not name a product or a company.
- Do not add code comments of any kind. License headers are the only exception.
- Keep a pull request to about 200 non-test lines. 400 non-test lines is the hard cap.
- Open one pull request per ticket.
- Never rebase or force-push.
- Merge `main` only to resolve a conflict.
- Before you push, run `./gradlew check`.
- Anything that matters is a build check, not README text.
- A new convention adds `src/main/plugins/<id>.properties`, `docs/conventions/<id>.md` and an entry class in `src/test/kotlin/conventions/matrix`, and never edits a shared list. `./gradlew updateConventionIndex` writes the README index. `check` fails when one of them is missing or the index is stale.
- Nested test builds run offline. If a test needs a dependency that `check` in its matrix entry does not resolve, add a build script that resolves it to `dependencyScripts` in that entry. CI starts without a warm cache, so it fails when an entry is missing.
