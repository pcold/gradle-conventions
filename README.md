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

## Conventions

<!-- conventions:begin -->
<!-- conventions:a -->
- [`conventions.application`](docs/conventions/conventions.application.md)
<!-- conventions:b -->
- [`conventions.build-id`](docs/conventions/conventions.build-id.md)
<!-- conventions:c -->
- [`conventions.claude-setup`](docs/conventions/conventions.claude-setup.md)
- [`conventions.coverage`](docs/conventions/conventions.coverage.md)
<!-- conventions:d -->
- [`conventions.diff-coverage`](docs/conventions/conventions.diff-coverage.md)
- [`conventions.diff-size`](docs/conventions/conventions.diff-size.md)
<!-- conventions:e -->
<!-- conventions:f -->
- [`conventions.frontend`](docs/conventions/conventions.frontend.md)
<!-- conventions:g -->
<!-- conventions:h -->
<!-- conventions:i -->
<!-- conventions:j -->
- [`conventions.jooq`](docs/conventions/conventions.jooq.md)
<!-- conventions:k -->
- [`conventions.kotlin-jvm`](docs/conventions/conventions.kotlin-jvm.md)
- [`conventions.kotlin-lint`](docs/conventions/conventions.kotlin-lint.md)
- [`conventions.ktor`](docs/conventions/conventions.ktor.md)
<!-- conventions:l -->
<!-- conventions:m -->
- [`conventions.migrations`](docs/conventions/conventions.migrations.md)
<!-- conventions:n -->
- [`conventions.no-comments`](docs/conventions/conventions.no-comments.md)
- [`conventions.npm-checks`](docs/conventions/conventions.npm-checks.md)
<!-- conventions:o -->
<!-- conventions:p -->
- [`conventions.placeholder`](docs/conventions/conventions.placeholder.md)
<!-- conventions:q -->
<!-- conventions:r -->
<!-- conventions:s -->
- [`conventions.settings`](docs/conventions/conventions.settings.md)
<!-- conventions:t -->
- [`conventions.testing`](docs/conventions/conventions.testing.md)
<!-- conventions:u -->
- [`conventions.ui-no-comments`](docs/conventions/conventions.ui-no-comments.md)
<!-- conventions:v -->
- [`conventions.version-literals`](docs/conventions/conventions.version-literals.md)
<!-- conventions:w -->
<!-- conventions:x -->
<!-- conventions:y -->
<!-- conventions:z -->
<!-- conventions:end -->
