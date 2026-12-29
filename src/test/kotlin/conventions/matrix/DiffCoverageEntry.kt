package conventions.matrix

import conventions.CoveragePluginTest
import conventions.DiffCoveragePluginTest
import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest
import conventions.harness.Violation

class DiffCoverageEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "conventions.diff-coverage",
        violation = Violation("fun untested(): Int = 0", "changed lines covered (0%), minimum 80%"),
        alwaysRuns = CoveragePluginTest.ALWAYS_RUNS + DiffCoveragePluginTest.ALWAYS_RUNS,
        configuration = "diffCoverage { checkEnabled = true }",
        toleratedDeprecations = CoveragePluginTest.KOVER_DEPRECATIONS,
        requiredPlugins = mapOf("org.jetbrains.kotlinx.kover" to "kover"),
    )
}
