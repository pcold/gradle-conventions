package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest
import dev.pmcb.conventions.harness.Violation

class NoCommentsEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.no-comments",
        violation = Violation("// hidden", "NoComments: comment is not allowed."),
    )
}
