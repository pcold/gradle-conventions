package conventions.matrix

import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest
import conventions.harness.Violation

class NoCommentsEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "conventions.no-comments",
        violation = Violation("// hidden", "NoComments: comment is not allowed."),
    )
}
