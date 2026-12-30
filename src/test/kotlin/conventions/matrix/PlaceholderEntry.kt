package conventions.matrix

import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest

class PlaceholderEntry : MatrixEntry {
    override val plugin = PluginUnderTest("conventions.placeholder")
}
