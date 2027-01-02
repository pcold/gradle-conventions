package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.CoverageFixture
import dev.pmcb.conventions.DiffCoveragePluginTest
import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest
import dev.pmcb.conventions.harness.Violation

class DiffCoverageEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.diff-coverage",
        violation = Violation("fun untested(): Int = 0", "changed lines covered (0%), minimum 80%"),
        alwaysRuns = CoverageFixture.ALWAYS_RUNS + DiffCoveragePluginTest.ALWAYS_RUNS,
        configuration = "diffCoverage { checkEnabled = true }",
        toleratedDeprecations = CoverageFixture.KOVER_DEPRECATIONS,
        requiredPlugins = mapOf("org.jetbrains.kotlinx.kover" to "kover"),
    )
}
