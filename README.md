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

Apply `conventions.npm-checks` next to `alias(conventions.plugins.node.gradle)` to check npm projects other than the front end. Register each one by name in the `npmChecks` block, for example `register("docs") { directory = file("docs"); scripts = listOf("lint", "format:check") }`:

| Setting | Default |
| --- | --- |
| `directory` | required; holds `package.json` and the lockfile |
| `scripts` | required; the npm scripts that `check` runs |
| `taskPrefix` | the registered name |
| `installArgs` | empty; added after `npm ci` |
| `sourcePatterns` | `**`; files in `directory` that the scripts read |
| `excludePatterns` | empty; files that `sourcePatterns` matches but the scripts do not read |
| `nodeVersion` | the shared catalog's version; must meet the security floor of its major version |

The example adds `docsInstall`, `docsLint` and `docsFormatCheck`. A script runs again when the manifest, the lockfile, `.npmrc`, `.gitignore`, the root `.editorconfig` or a source file changes. Installed dependencies and the module's build directory are never source files. Exclude other generated files, such as coverage reports, with `excludePatterns`. Environment variables and files outside `directory` are not tracked, so declare those a script reads with `tasks.named { it == "docsLint" }.configureEach { inputs.file("shared.json") }`. Do the same on `docsInstall` for other files that the installation reads, such as patches.

The build fails when two tasks would get the same name, when two registrations share a directory, and when `package.json` does not define a script. Projects with the front end's Node version use the front end's installation, and every other version is installed once per module with the npm it bundles, not `node.npmVersion`. The Node plugin adds a repository to the module. By default, Gradle then ignores the repositories in the settings file for that module, so declare the ones it needs in the module too.

`conventions.no-comments` fails `check` on comments in the Kotlin code under `src/`. `noCommentsFix` deletes them and removes them from `no-comments-baseline.xml`. License headers stay, and so do `ktlint-disable` and `detekt:disable` comments with a reason after `--`, `—` or `because`. A one-line reason that starts with `--`, `—`, `:` or `because` stays directly after or below a `@Suppress` that is alone on its line. `@Suppress("NoComments")` and `@Suppress("all")` silence neither task. Before it deletes anything, `noCommentsFix` writes each `TODO`, `FIXME`, `HACK` and workaround comment to a new `build/reports/no-comments/todos-<n>.md`. Run `./gradlew noCommentsFix --preview` to list the comments and write `todos-preview.md` without changing the code.
