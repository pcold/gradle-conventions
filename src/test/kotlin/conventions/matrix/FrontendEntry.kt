package conventions.matrix

import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest

class FrontendEntry : MatrixEntry {
    override val plugin = PluginUnderTest("conventions.frontend")
}
