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

`conventions.ui-no-comments` fails `check` on comments in the TypeScript under `ui/`. It runs the ESLint (9.24 or later) and `typescript-eslint` installed there, so make both `uiNoComments` and `uiNoCommentsBaseline` depend on the task that installs them. `uiNoCommentsBaseline` records the number of existing comments per file in `ui-no-comments-baseline.json`. Add globs for generated files to `uiNoComments.generated`.
