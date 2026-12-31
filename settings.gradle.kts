plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    versionCatalogs.create("conventions") {
        from(files("gradle/conventions.versions.toml"))
    }
}

rootProject.name = "gradle-conventions"

include("jooq-transactor")
