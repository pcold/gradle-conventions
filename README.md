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

Apply `conventions.migrations` in each module that owns versioned SQL migrations. Register every migrations directory by name in the `migrations` block, for example `register("main") { directory.set("db/migration") }`. Paths are relative to the root of the Git repository:

| Setting | Default |
| --- | --- |
| `directory` | required |
| `latestMigrationFile` | not set; when set, its only line must be the path, inside `directory`, of the migration with the highest version |
| `baseRef` | `"origin/main"` |
| `modeChangePolicy` | `ModeChangePolicy.REJECT`; `ModeChangePolicy.ALLOW` accepts a landed migration when only its file mode changed, and needs `import conventions.ModeChangePolicy` |

The plugin adds one task per directory to `check`, such as `checkMainMigrations`. The task fails when a migration that landed before the branch was edited, deleted or renamed, in the current commit or in the working tree, and when a new migration has a malformed name, a version that is already taken or a version that is not above the landed ones. Names must have the form `V<integer>__<description>.sql`. The history of `baseRef` must be available, so fetch it in full in CI.

Apply `conventions.frontend` next to `alias(conventions.plugins.node.gradle)` for a front end in `ui/`. It downloads Node and adds `uiInstall` (`npm ci`), `uiBuild`, `uiTest`, `uiLint` and `uiFormatCheck`; `check` runs the last three. The `frontend` extension has these settings:

| Setting | Default |
| --- | --- |
| `nodeVersion` | the shared catalog's version; fails the build unless its major version has a security floor and it meets that floor |
| `directory` | `ui` |
| `installArgs` | empty; added after `npm ci` |
| `installInputs` | empty; other files the installation reads, such as patches |
| `sourceDirs` | `src` in the front-end directory |
| `extraInputs` | empty; files or file trees that every script reads |
| `ignoredFiles` | `.DS_Store` and `.eslintcache`; names of files that scripts write directly into the front-end directory |
| `build`, `test`, `lint`, `formatCheck` | `script` is `build`, `test:coverage`, `lint` or `format:check`; `inputs` is empty |
| `outputDir` | `dist` in the front-end directory; `uiBuild` clears it before the script runs |
| `resourcePath` | unset; set it to bundle `outputDir` into the main resources under that path |
| `lcovReport` | `coverage/lcov.info` in the front-end directory; `uiTest` fails if the script does not write it. Add its name to `ignoredFiles` if it is directly in the front-end directory and does not end in `.info` |
| `additionalTestOutputs` | empty; other directories the tests write, such as `ui/test-report` |

Files directly in the front-end directory, `public/` and the root `.editorconfig` are inputs when they exist, except `ignoredFiles` and files that end in `.info` or `.tsbuildinfo`. List other files that a script reads in `extraInputs` or in the `inputs` of that script. Environment variables are not inputs, so declare those a script reads with `inputs.property` on its task.

When the settings file declares repositories or sets a `repositoriesMode` that overrides project repositories, `conventions.settings` adds the Node download repository there and `node.distBaseUrl` is locked. Declare a Node mirror as a repository in the settings file instead, or in the module when the module has repositories of its own, because Gradle then ignores the ones in settings by default.

A task that sets an input from `frontend.nodeExecutable` runs after `uiInstall` and uses the same Node.

When more than one module applies the plugin, set `conventions.frontend.taskPrefix` in the `gradle.properties` of the others. The prefix `admin` gives `adminUiInstall`.
