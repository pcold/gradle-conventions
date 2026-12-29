package conventions.matrix

import conventions.DiffSizePluginTest
import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest
import conventions.harness.Violation

class DiffSizeEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "conventions.diff-size",
        violation = Violation(List(401) { "val n$it = $it" }.joinToString("\n"), "over the cap of 400"),
        alwaysRuns = DiffSizePluginTest.ALWAYS_RUNS,
        writes = setOf(".githooks/pre-push", ".git/config"),
    )
}
