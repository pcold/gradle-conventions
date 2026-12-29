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

Apply `conventions.kotlin-lint` in each Kotlin module, next to the Kotlin plugin, `alias(conventions.plugins.detekt)` and `alias(conventions.plugins.ktlint)`. In a multi-module build, the root project can declare those three with `apply false`. `check` fails on every detekt or ktlint violation, and also when detekt has no classpath or meets code that does not resolve. The `kotlinLint` extension belongs to that module only:

| Setting | Default |
| --- | --- |
| `analyzedSourceSets` | every source set with a directory that is not generated |
| `generatedDirectories` | the build directory; code inside these directories is not analyzed or formatted |
| `additionalSources("main")` | empty; directories to analyze and format with that source set |
| `additionalLintClasspath` | empty; added to the compile classpath of each source set |
| `detektJvmTarget` | the JVM target of `compileKotlin` |
| `detektConfig` | empty; files layered over the shared detekt configuration |
| `baseline` | `detekt-baseline.xml` in the module |
| `formattingOverrides` | empty; `.editorconfig` properties that replace or extend the [shared formatting rules](src/main/resources/conventions/formatting.properties) |
| `testDependsOnDetekt`, `testDependsOnKtlint` | `true` |

`detekt` runs one task per source set, such as `detektMain`. `detektBaseline` writes one baseline per source set, such as `detekt-baseline-main.xml`. A source set without its own file uses `baseline`. The build fails when a module changes `detekt.config` or `ktlint.additionalEditorconfig` directly, because that would drop the shared rules.

ktlint gets the shared formatting rules without an `.editorconfig` file. When an `.editorconfig` file sets one of them to another value, `checkEditorConfig` fails.

Apply `conventions.migrations` in each module that owns versioned SQL migrations. Register every migrations directory by name in the `migrations` block, for example `register("main") { directory.set("db/migration") }`. Paths are relative to the root of the Git repository:

| Setting | Default |
| --- | --- |
| `directory` | required |
| `latestMigrationFile` | not set; when set, its only line must be the path, inside `directory`, of the migration with the highest version |
| `baseRef` | `"origin/main"` |
| `modeChangePolicy` | `ModeChangePolicy.REJECT`; `ModeChangePolicy.ALLOW` accepts a landed migration when only its file mode changed, and needs `import conventions.ModeChangePolicy` |

The plugin adds one task per directory to `check`, such as `checkMainMigrations`. The task fails when a migration that landed before the branch was edited, deleted or renamed, in the current commit or in the working tree, and when a new migration has a malformed name, a version that is already taken or a version that is not above the landed ones. Names must have the form `V<integer>__<description>.sql`. The history of `baseRef` must be available, so fetch it in full in CI.
