## Why

- A version typed into a build script does not follow the version catalog, so an update of the catalog misses it and modules can build against different releases of one library.
- A rule that versions belong in the catalog has to be repeated in each review if it is only written down. Here `check` fails on the most common forms.
- An existing build can rarely replace every typed version at once. With the allowlist it can turn the check on first, and the list may only shrink after that.

## Usage

Apply `conventions.version-literals` to the root project to fail `check` on versions typed into tracked Gradle scripts. It reports a version only when it is a plain string in one of these calls:

- A dependency call inside a `dependencies { }` block with `"group:name:version"`, with a `version` argument or map entry, or, in Kotlin, with the version as the third argument. The version must be a direct argument of the call. The calls are `api`, `implementation`, `classpath`, `kapt`, `ksp`, `platform` and `enforcedPlatform`, names that start with `kapt` or `ksp`, and names that end in `Api`, `Implementation`, `Only`, `Processor` or `Plugins`.
- `id(...)`, `kotlin(...)` or `alias(...)` followed by `version "1.0"` or `.version("1.0")`.

Every other form passes, including the same dependency calls outside a `dependencies { }` block, variables, concatenation, interpolated versions, lists and maps in brackets, rich versions, `add(...)`, resolution rules, tool versions and catalogs declared in a script. For these conventions only, the pinned version is allowed in both kinds of call. The `versionLiterals` extension configures the check:

- `includePatterns` and `excludePatterns` are git glob patterns relative to the repository root. By default every `.gradle` and `.gradle.kts` file is scanned.
- `allowlistFile` defaults to `version-literal-allowlist.txt`. Each line is `path:literal` as printed in the failure, once per occurrence. Lines that start with `#` are ignored.
- `baseRef` defaults to `origin/main`. The allowlist may only shrink relative to the merge base with it. A new allowlist may list only literals that the merge base already contains. An entry cannot follow a moved or renamed script, so replace its literals in the same change. With an allowlist, the history of `baseRef` must be available, so fetch it in full in CI.
- `sharedVersion` defaults to the `conventions.version` property, or to the applied release without one. Read it from any other property with `providers.gradleProperty`.
