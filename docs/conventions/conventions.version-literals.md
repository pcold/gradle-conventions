Apply `conventions.version-literals` to the root project to fail `check` on dependency and plugin versions in tracked Gradle scripts. A version passes only when it is read from a version catalog. A plugin version may also come from `providers.gradleProperty("name").get()` or a property delegated `by settings`, because a settings script cannot use a catalog in its `plugins` block. A variable counts as every value that the same script assigns to it, before or after the use, and a change such as `v += "-jre"` makes it fail. Any other version in a dependency or plugin declaration fails, including `ext` maps and reads with a fallback value. For these conventions only, the pinned version and any variable are allowed too. The `versionLiterals` extension configures the check:

- `includePatterns` and `excludePatterns` are git glob patterns relative to the repository root. By default every `.gradle` and `.gradle.kts` file is scanned.
- `allowlistFile` defaults to `version-literal-allowlist.txt`. Each line is `path:literal` as printed in the failure, once per occurrence. Lines that start with `#` are ignored.
- `baseRef` defaults to `origin/main`. The allowlist may only shrink relative to the merge base with it. A new allowlist may list only literals that the merge base already contains. With an allowlist, the history of `baseRef` must be available, so fetch it in full in CI.
- `catalogNames` adds catalogs that only an included build declares. The root project's catalogs are always known.
- `sharedVersion` defaults to the `conventions.version` property, or to the applied release without one. Read it from any other property with `providers.gradleProperty`.

The check does not report:

- tool versions, such as `version.set("1.0")`
- maps built with `Pair("version", "1.0")` or `map["version"] = "1.0"`
- coordinates that a function call assembles, such as `listOf("com.example", "lib", "1.0").joinToString(":")`
- a string such as `"$lib:$tool"`, unless the script shows that `lib` holds a group and a name or that `tool` is a version
- a coordinate outside a dependency block whose version has no digit and no word such as `latest` or `SNAPSHOT`, or whose group has no dot and is not the start of the name
