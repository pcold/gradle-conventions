# Review contract

The [README](../README.md) and [AGENTS.md](../AGENTS.md) describe the intended behavior.

## What to check

1. **Correctness.** The change MUST do what its description says, including plugin application and pinning from a git tag.
2. **Privacy.** Code, docs, and commits MUST stay generic, with no product names, company names, or secrets.
3. **Comments.** A change MUST NOT add code comments. License headers are the only exception.
4. **Workflows.** Shared workflows MAY track `main`. Jobs MUST get only the permissions they need. Runners MUST be hosted or spot.
5. **Tests and docs.** A behavior change SHOULD include a test that fails without it. The README MUST match how a consumer pins a version.
6. **Scope.** A pull request SHOULD make one logical change and stay within the line limits in AGENTS.md.

## Severity

- **DEFECT**: a bug, or a violation of a MUST or MUST NOT.
- **NEEDS JUSTIFICATION**: a violation of a SHOULD.
- **NIT**: a preference that no rule covers.

Report a problem only if you can name the input or state that causes it.
