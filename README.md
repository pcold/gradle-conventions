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

`conventions.no-comments` fails `check` on comments in the Kotlin code under `src/`. `noCommentsFix` deletes them and removes them from `no-comments-baseline.xml`. License headers stay, and so do `ktlint-disable` and `detekt:disable` comments with a reason. A one-line reason that starts with `--`, `—`, `:` or `because` stays directly after or below a `@Suppress` that is alone on its line. The task first writes each `TODO`, `FIXME`, `HACK` and workaround comment to a new `build/reports/no-comments/todos-<n>.md`. Run `./gradlew noCommentsFix --preview` to list the comments and write `todos-preview.md` without changing the code.
