package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.CoverageFixture
import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest
import dev.pmcb.conventions.harness.Violation

class CoverageEntry : MatrixEntry {
    private val answerSpec = """
        import io.kotest.core.spec.style.FunSpec

        class AnswerSpec : FunSpec({
            test("answer") {
                check(answer() == 42)
            }
        })
    """.trimIndent() + "\n"

    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.coverage",
        violation = Violation("fun untested(): Int = 0", "expected minimum is 85"),
        alwaysRuns = CoverageFixture.ALWAYS_RUNS,
        configuration = "apply(plugin = \"dev.pmcb.conventions.testing\")",
        moduleFiles = mapOf("src/test/kotlin/AnswerSpec.kt" to answerSpec),
        toleratedDeprecations = CoverageFixture.KOVER_DEPRECATIONS,
        requiredPlugins = mapOf("org.jetbrains.kotlinx.kover" to "kover"),
    )
}
