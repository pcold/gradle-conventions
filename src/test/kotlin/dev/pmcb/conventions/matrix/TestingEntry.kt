package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest
import dev.pmcb.conventions.harness.Violation

class TestingEntry : MatrixEntry {
    private val sampleSpec = """
        import io.kotest.core.spec.style.FunSpec

        class SampleSpec : FunSpec({
            test("no broken class") {
                check(javaClass.getResource("/Broken.class") == null) { "SampleSpec found a broken class" }
            }
        })
    """.trimIndent() + "\n"

    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.testing",
        violation = Violation("class Broken", "SampleSpec found a broken class"),
        moduleFiles = mapOf("src/test/kotlin/SampleSpec.kt" to sampleSpec),
        dependencyScripts = listOf("testcontainersEnabled", "testcontainersPostgresEnabled").map {
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm)
                id("dev.pmcb.conventions.testing")
            }
            testConventions { $it = true }
            """.trimIndent()
        },
    )
}
