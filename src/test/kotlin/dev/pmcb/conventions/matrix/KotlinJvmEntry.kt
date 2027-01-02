package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.KotlinJvmPluginTest
import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest
import dev.pmcb.conventions.harness.Violation

class KotlinJvmEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.kotlin-jvm",
        violation = Violation(
            "context(value: String) fun greeting(): String = value",
            "The feature \"context parameters\"",
        ),
        alwaysRuns = KotlinJvmPluginTest.ALWAYS_RUNS,
        dependencyScripts = listOf(
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm)
                alias(conventions.plugins.kotlin.serialization)
            }
            dependencies { implementation(conventions.kotlinx.serialization.json) }
            """.trimIndent(),
        ),
    )
}
