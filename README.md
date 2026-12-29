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
