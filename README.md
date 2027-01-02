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
    id("dev.pmcb.conventions.settings")
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
```

`build.gradle.kts`:

```kotlin
plugins {
    alias(conventions.plugins.kotlin.jvm)
    id("dev.pmcb.conventions.kotlin-jvm")
    id("dev.pmcb.conventions.testing")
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
- [`dev.pmcb.conventions.application`](docs/conventions/dev.pmcb.conventions.application.md)
<!-- conventions:b -->
- [`dev.pmcb.conventions.build-id`](docs/conventions/dev.pmcb.conventions.build-id.md)
<!-- conventions:c -->
- [`dev.pmcb.conventions.claude-setup`](docs/conventions/dev.pmcb.conventions.claude-setup.md)
- [`dev.pmcb.conventions.container-image`](docs/conventions/dev.pmcb.conventions.container-image.md)
- [`dev.pmcb.conventions.coverage`](docs/conventions/dev.pmcb.conventions.coverage.md)
<!-- conventions:d -->
- [`dev.pmcb.conventions.diff-coverage`](docs/conventions/dev.pmcb.conventions.diff-coverage.md)
- [`dev.pmcb.conventions.diff-size`](docs/conventions/dev.pmcb.conventions.diff-size.md)
<!-- conventions:e -->
<!-- conventions:f -->
- [`dev.pmcb.conventions.frontend`](docs/conventions/dev.pmcb.conventions.frontend.md)
<!-- conventions:g -->
<!-- conventions:h -->
<!-- conventions:i -->
<!-- conventions:j -->
- [`dev.pmcb.conventions.jooq`](docs/conventions/dev.pmcb.conventions.jooq.md)
<!-- conventions:k -->
- [`dev.pmcb.conventions.kotlin-jvm`](docs/conventions/dev.pmcb.conventions.kotlin-jvm.md)
- [`dev.pmcb.conventions.kotlin-lint`](docs/conventions/dev.pmcb.conventions.kotlin-lint.md)
- [`dev.pmcb.conventions.ktor`](docs/conventions/dev.pmcb.conventions.ktor.md)
<!-- conventions:l -->
<!-- conventions:m -->
- [`dev.pmcb.conventions.migrations`](docs/conventions/dev.pmcb.conventions.migrations.md)
<!-- conventions:n -->
- [`dev.pmcb.conventions.no-comments`](docs/conventions/dev.pmcb.conventions.no-comments.md)
- [`dev.pmcb.conventions.npm-checks`](docs/conventions/dev.pmcb.conventions.npm-checks.md)
<!-- conventions:o -->
<!-- conventions:p -->
- [`dev.pmcb.conventions.placeholder`](docs/conventions/dev.pmcb.conventions.placeholder.md)
<!-- conventions:q -->
<!-- conventions:r -->
<!-- conventions:s -->
- [`dev.pmcb.conventions.settings`](docs/conventions/dev.pmcb.conventions.settings.md)
<!-- conventions:t -->
- [`dev.pmcb.conventions.testing`](docs/conventions/dev.pmcb.conventions.testing.md)
<!-- conventions:u -->
- [`dev.pmcb.conventions.ui-no-comments`](docs/conventions/dev.pmcb.conventions.ui-no-comments.md)
<!-- conventions:v -->
<!-- conventions:w -->
<!-- conventions:x -->
<!-- conventions:y -->
<!-- conventions:z -->
<!-- conventions:end -->
