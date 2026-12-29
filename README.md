Shared Gradle convention plugins.

`settings.gradle.kts`:

```kotlin
sourceControl {
    gitRepository(uri("https://github.com/pcold/gradle-conventions.git")) {
        producesModule("conventions:gradle-conventions")
    }
}
```

`build.gradle.kts`:

```kotlin
plugins {
    id("conventions.placeholder") version "0.1.0"
}
```
