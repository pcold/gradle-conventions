package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest
import dev.pmcb.conventions.harness.Violation

class KotlinLintEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.kotlin-lint",
        violation = Violation("class  Spaced", "Unnecessary long whitespace"),
        alwaysRuns = mapOf("checkEditorConfig" to "It reads .editorconfig files that Gradle does not track."),
        configuration = "kotlinLint { detektConfig.from(\"detekt.yml\") }",
        moduleFiles = mapOf("detekt.yml" to "style:\n  FunctionOnlyReturningConstant:\n    active: false\n"),
        requiredPlugins = mapOf("dev.detekt" to "detekt", "org.jlleitschuh.gradle.ktlint" to "ktlint"),
        dependencyScripts = listOf(
            """
            plugins { alias(conventions.plugins.kotlin.jvm) }
            dependencies {
                implementation("io.github.oshai:kotlin-logging-jvm:8.0.7")
                implementation("org.slf4j:slf4j-api:2.0.20")
            }
            """.trimIndent(),
            """
            plugins { alias(conventions.plugins.kotlin.jvm) }
            dependencies {
                compileOnly(conventions.detekt.api)
                compileOnly("org.junit.jupiter:junit-jupiter-api:5.13.4")
            }
            """.trimIndent(),
            """
            plugins { alias(conventions.plugins.kotlin.jvm) }
            dependencies {
                implementation(conventions.jooq)
                implementation(conventions.jooq.kotlin.coroutines)
                implementation(conventions.kotest.assertions.core)
                implementation(conventions.kotlinx.coroutines.core)
            }
            """.trimIndent(),
            """
            plugins { alias(conventions.plugins.kotlin.jvm) }
            dependencies {
                implementation(conventions.ktor.server.core)
                implementation(conventions.kotlinx.coroutines.core)
            }
            """.trimIndent(),
        ),
    )
}
