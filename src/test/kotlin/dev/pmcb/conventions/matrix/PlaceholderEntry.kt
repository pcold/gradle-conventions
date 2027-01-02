package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest

class PlaceholderEntry : MatrixEntry {
    override val plugin = PluginUnderTest("dev.pmcb.conventions.placeholder")
}
