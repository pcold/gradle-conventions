package conventions.matrix

import conventions.KotlinJvmPluginTest
import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest
import conventions.harness.Violation

class KotlinJvmEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "conventions.kotlin-jvm",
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
