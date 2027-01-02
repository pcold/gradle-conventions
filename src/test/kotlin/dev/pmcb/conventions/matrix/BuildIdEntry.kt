package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest

class BuildIdEntry : MatrixEntry {
    override val plugin = PluginUnderTest("dev.pmcb.conventions.build-id", tasks = listOf("jar", "check"))
}
