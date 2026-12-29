Shared Gradle convention plugins.

`settings.gradle.kts`:

```kotlin
pluginManagement {
    includeBuild("../gradle-conventions")
}
```

`build.gradle.kts`:

```kotlin
plugins {
    id("conventions.placeholder") version "0.1.0"
}
```
