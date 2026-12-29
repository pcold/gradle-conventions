package conventions.matrix

import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest

class BuildIdEntry : MatrixEntry {
    override val plugin = PluginUnderTest("conventions.build-id", tasks = listOf("jar", "check"))
}
