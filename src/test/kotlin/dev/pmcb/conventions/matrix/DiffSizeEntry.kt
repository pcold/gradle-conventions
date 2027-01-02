package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.DiffSizePluginTest
import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest
import dev.pmcb.conventions.harness.Violation

class DiffSizeEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.diff-size",
        violation = Violation(List(401) { "val n$it = $it" }.joinToString("\n"), "over the cap of 400"),
        alwaysRuns = DiffSizePluginTest.ALWAYS_RUNS,
        writes = setOf(".githooks/pre-push", ".git/config"),
    )
}
