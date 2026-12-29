package conventions.matrix

import conventions.CoveragePluginTest
import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest
import conventions.harness.Violation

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
        "conventions.coverage",
        violation = Violation("fun untested(): Int = 0", "expected minimum is 85"),
        alwaysRuns = CoveragePluginTest.ALWAYS_RUNS,
        configuration = "apply(plugin = \"conventions.testing\")",
        moduleFiles = mapOf("src/test/kotlin/AnswerSpec.kt" to answerSpec),
        toleratedDeprecations = CoveragePluginTest.KOVER_DEPRECATIONS,
        requiredPlugins = mapOf("org.jetbrains.kotlinx.kover" to "kover"),
    )
}
