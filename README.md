Shared Gradle convention plugins.

```sh
git clone --branch 0.1.0 https://github.com/pcold/gradle-conventions.git ../gradle-conventions
```

`gradle.properties`:

```properties
conventions.version=0.1.0
daemonHeapFloor=2g
org.gradle.jvmargs=-Xmx2g
toolchainResolver.version=1.0.0
```

`settings.gradle.kts`:

```kotlin
pluginManagement {
    includeBuild("../gradle-conventions")
    plugins {
        id("org.gradle.toolchains.foojay-resolver-convention") version providers.gradleProperty("toolchainResolver.version").get()
    }
}

plugins {
    id("conventions.settings")
    id("org.gradle.toolchains.foojay-resolver-convention")
}
```

`build.gradle.kts`:

```kotlin
plugins {
    alias(conventions.plugins.kotlin.jvm)
    id("conventions.kotlin-jvm")
    id("conventions.testing")
}

kotlinJvm {
    contextParameters = true
}

testConventions {
    defaultTestForks = 4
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

Apply `conventions.testing` in each module with Kotest specs. It adds the `kotest` bundle to `testImplementation`, runs every `Test` task on the JUnit Platform with full exception logging, and passes `-Dkotest.filter.specs` and `-Dkotest.filter.tests` on to the tests. The `testConventions` extension belongs to that module only. Set it before anything creates the tasks, because a value cannot change once a task has read it.

| Setting | Default |
| --- | --- |
| `defaultTestForks` | `2`; `-PtestForks` takes precedence |
| `testMaxHeapSize` | Gradle's default |
| `testInputs` | empty; other files that the tests read |
| `forwardedSystemProperties`, `forwardedEnvironmentVariables` | empty; names to pass from the Gradle invocation to the tests and track as inputs |
| `sharedKotestConfigEnabled` | `true` |
| `kotestExtensions` | empty; names of Kotest extension classes with a public no-argument constructor |
| `testcontainersEnabled` | `false`, or `true` with `testcontainersPostgresEnabled` |
| `testcontainersPostgresEnabled` | `false`; adds the Testcontainers 2 Postgres module |
| `testcontainersImagePrefix` | `"mirror.gcr.io/"`; must end with a slash |
| `testcontainersMirrorMode` | `GITHUB_ACTIONS`; `ALWAYS` also uses the prefix elsewhere, and `NEVER` turns it off; import `conventions.TestcontainersMirrorMode` |

The shared Kotest configuration runs specs, and the top-level tests in each spec, in random order. Each `Test` task logs its `KOTEST_ORDER_SEED`, and each spec prints it to the test report. Set that environment variable to the printed value, with the same number of forks, to replay the order. A spec that sets its own test order keeps it, and the tests of an `AnnotationSpec` are not shuffled. The build fails if the module has another Kotest project configuration. A `Test` task with its own source set needs that source set to extend `testRuntimeOnly`, which holds the shared configuration.

With `testcontainersEnabled`, the module gets Testcontainers 2 and the Kotest extension for it, and every `Test` and `JavaExec` task gets the image prefix and, where the raw Docker Desktop socket exists on macOS, the settings to use it. The prefix takes precedence over `testcontainers.properties`, so with `ALWAYS` that file does not need one. A `TESTCONTAINERS_HUB_IMAGE_NAME_PREFIX` environment variable takes precedence over the setting, and the socket settings are left out when `DOCKER_HOST` is set. Another convention plugin can reuse this through `Testcontainers.configure`.

Apply `conventions.migrations` in each module that owns versioned SQL migrations. Register every migrations directory by name in the `migrations` block, for example `register("main") { directory.set("db/migration") }`. Paths are relative to the root of the Git repository:

| Setting | Default |
| --- | --- |
| `directory` | required |
| `latestMigrationFile` | not set; when set, its only line must be the path, inside `directory`, of the migration with the highest version |
| `baseRef` | `"origin/main"` |
| `modeChangePolicy` | `ModeChangePolicy.REJECT`; `ModeChangePolicy.ALLOW` accepts a landed migration when only its file mode changed, and needs `import conventions.ModeChangePolicy` |

The plugin adds one task per directory to `check`, such as `checkMainMigrations`. The task fails when a migration that landed before the branch was edited, deleted or renamed, in the current commit or in the working tree, and when a new migration has a malformed name, a version that is already taken or a version that is not above the landed ones. Names must have the form `V<integer>__<description>.sql`. The history of `baseRef` must be available, so fetch it in full in CI.

`conventions.no-comments` fails `check` on comments in the Kotlin code under `src/`. `noCommentsFix` deletes them and removes them from `no-comments-baseline.xml`. License headers stay, and so do `ktlint-disable` and `detekt:disable` comments with a reason after `--`, `—` or `because`. A one-line reason that starts with `--`, `—`, `:` or `because` stays directly after or below a `@Suppress` that is alone on its line. `@Suppress("NoComments")` and `@Suppress("all")` silence neither task. Before it deletes anything, `noCommentsFix` writes each `TODO`, `FIXME`, `HACK` and workaround comment to a new `build/reports/no-comments/todos-<n>.md`. Run `./gradlew noCommentsFix --preview` to list the comments and write `todos-preview.md` without changing the code.

Apply `conventions.version-literals` to the root project to fail `check` on dependency and plugin versions in tracked Gradle scripts. A version passes only when it is read from a version catalog. A plugin version may also come from `providers.gradleProperty("name").get()` or a property delegated `by settings`, because a settings script cannot use a catalog in its `plugins` block. A variable counts as the value that the same script assigns to it. Anything else fails, including `ext` maps and reads with a fallback value. For these conventions only, the pinned version and any variable are allowed too. The `versionLiterals` extension configures the check:

- `includePatterns` and `excludePatterns` are git glob patterns relative to the repository root. By default every `.gradle` and `.gradle.kts` file is scanned.
- `allowlistFile` defaults to `version-literal-allowlist.txt`. Each line is `path:literal` as printed in the failure, once per occurrence. Lines that start with `#` are ignored.
- `baseRef` defaults to `origin/main`. The allowlist may only shrink relative to the merge base with it. A new allowlist may list only literals that the merge base already contains.
- `catalogNames` adds catalogs that only an included build declares. The root project's catalogs are always known.
- `sharedVersion` defaults to the `conventions.version` property, or to the applied release without one. Read it from any other property with `providers.gradleProperty`.
