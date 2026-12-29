# gradle-conventions

Shared Gradle convention plugins for JVM projects.

## Consume a pinned version

Tag a release here. The tag name is the version consumers request, so tag `0.1.0` is requested as `0.1.0`. Consumers need no registry credentials. Gradle checks out that tag and builds the plugins. Consumers must run Gradle itself on JDK 21 or later, because the plugins are built for Java 21 and load in the consumer's Gradle daemon. The auto-provisioned Java 21 toolchain is only used to compile this repo's plugins.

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
