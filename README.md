Shared Gradle convention plugins.

```sh
git clone --branch 0.1.0 https://github.com/pcold/gradle-conventions.git ../gradle-conventions
```

`gradle.properties`:

```properties
conventions.version=0.1.0
daemonHeapFloor=2g
org.gradle.jvmargs=-Xmx2g
```

`settings.gradle.kts`:

```kotlin
pluginManagement {
    includeBuild("../gradle-conventions")
}

plugins {
    id("conventions.settings")
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
```

`build.gradle.kts`:

```kotlin
plugins {
    alias(conventions.plugins.kotlin.jvm)
    id("conventions.kotlin-jvm")
}

kotlinJvm {
    contextParameters = true
}
```

The settings plugin imports the shared version catalog as `conventions`. To use another name, set `conventions.catalog` in `gradle.properties`.

Apply `conventions.kotlin-jvm` in each Kotlin module, next to the Kotlin plugin. The `kotlinJvm` extension belongs to that module only:

| Setting | Default |
| --- | --- |
| `javaVersion` | `25` |
| `languageVersion` | `"2.3"` |
| `apiVersion` | the language version |
| `contextParameters` | `false` |
| `compilerFlags`, `disabledCompilerFlags` | empty |
| `explicitApi()`, `serialization()` | not called |
| `daemonHeapFloor` | `"2g"`; `daemonHeapFloor` in `gradle.properties` takes precedence |
| `daemonHeapCheckEnabled` | `true`, or `daemonHeapCheckEnabled` in `gradle.properties` |

The toolchain resolver downloads the JDK for `javaVersion` when it is not installed.

The plugin adds `checkDaemonHeap` to `check`. It fails when the root `gradle.properties` has no `-Xmx` in `org.gradle.jvmargs`, or when that value or the running daemon's heap is below the floor. It runs once per build, so without a floor in `gradle.properties` the highest `daemonHeapFloor` of any module applies.

`serialization()` needs `alias(conventions.plugins.kotlin.serialization) apply false` in the `plugins` block.

Apply `conventions.version-literals` to the root project to fail `check` on dependency and plugin versions written in tracked build scripts, including versions interpolated from anything but a catalog. The pinned version of these conventions is allowed. For these conventions only, an interpolated version is also allowed, whatever the variable holds.

A settings script cannot use a catalog in its `plugins` block. When you apply this check, move a plugin version from there to `gradle.properties` and read it with `providers.gradleProperty("name").get()` in the `plugins` block of `pluginManagement`.

The `versionLiterals` extension configures the check:

- `includePatterns` and `excludePatterns` are globs relative to the git repository root. By default every `.gradle` and `.gradle.kts` file is scanned.
- `allowlistFile` defaults to `version-literal-allowlist.txt`. Each line is `path:literal` as printed in the failure, once per occurrence. Lines that start with `#` are ignored.
- `baseRef` defaults to `origin/main`. The allowlist may only shrink relative to the merge base with it. A new allowlist may list only literals that the merge base already contains.
- `sharedVersion` defaults to the `conventions.version` property, or to the applied release without one. Read it from any other property with `providers.gradleProperty`.
