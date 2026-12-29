# gradle-conventions

Shared Gradle convention plugins for JVM projects.

## Consume a pinned version

Tag a release here. The tag name is the version consumers request, so tag `0.1.0` is requested as `0.1.0`. Consumers need no registry credentials. Gradle checks out that tag and builds the plugins. A Java 21 toolchain is used and auto-provisioned.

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
buildscript {
    dependencies {
        classpath("conventions:gradle-conventions:0.1.0")
    }
}

apply(plugin = "conventions.placeholder")
```

`conventions.placeholder` is empty until later conventions replace it.

## Build

```sh
./gradlew check
```
