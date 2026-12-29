package conventions.matrix

import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest

class SettingsEntry : MatrixEntry {
    override val plugin = PluginUnderTest("conventions.settings", appliesToSettings = true)
}
