Shared Gradle convention plugins.

```sh
git clone --branch 0.1.0 https://github.com/pcold/gradle-conventions.git ../gradle-conventions
```

`gradle.properties`:

```properties
conventions.version=0.1.0
```

`settings.gradle.kts`:

```kotlin
pluginManagement {
    includeBuild("../gradle-conventions")
}

plugins {
    id("conventions.settings")
}
```

`build.gradle.kts`:

```kotlin
plugins {
    id("conventions.placeholder")
    alias(conventions.plugins.kotlin.jvm)
}
```

The settings plugin imports the shared version catalog as `conventions`. To use another name, set `conventions.catalog` in `gradle.properties`.

Apply `conventions.version-literals` to the root project to fail `check` on dependency and plugin versions written in tracked build scripts, including versions interpolated from anything but a catalog. The pinned version of these conventions is allowed. The `versionLiterals` extension configures the check:

- `includePatterns` and `excludePatterns` are globs relative to the git repository root. By default every `.gradle` and `.gradle.kts` file is scanned.
- `allowlistFile` defaults to `version-literal-allowlist.txt`. Each line is `path:literal` as printed in the failure, once per occurrence. Lines that start with `#` are ignored.
- `baseRef` defaults to `origin/main`. The allowlist may only shrink relative to the merge base with it. A new allowlist may list only literals that the merge base already contains.
- `sharedVersion` defaults to the `conventions.version` property, or to the applied release without one. Read it from any other property with `providers.gradleProperty`.
